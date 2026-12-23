//! Runs yt-dlp and FFmpeg, which ship with the app as one packed archive, and keeps yt-dlp current.

use crate::cancel::Cancel;
use crate::{http, regex};
use ring::digest;
use serde::Deserialize;
use std::fs::{self, File};
use std::io::{self, BufRead, BufReader, Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::{Mutex, RwLock};
use std::time::{Duration, SystemTime};

const LATEST_RELEASE: &str = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest";
const UPDATE_EVERY: Duration = Duration::from_secs(24 * 60 * 60);
const MAX_UPDATE_BYTES: usize = 32 << 20;
/// Loads the parts nearly every link needs once, so Python stores them compiled.
const WARM_UP: &str = "import sys; sys.path.insert(0, sys.argv[1]); import yt_dlp, yt_dlp.extractor.youtube, yt_dlp.extractor.generic";

pub struct Extractor {
    /// Holds the unpacked programs. Everything in it can be made again.
    home: PathBuf,
    cache: PathBuf,
    native_libs: PathBuf,
    ready: Mutex<bool>,
    /// Held for reading by running programs, and for writing while old versions are removed.
    in_use: RwLock<()>,
}

#[derive(Debug)]
pub enum Failure {
    Cancelled,
    Failed(String),
}

impl From<io::Error> for Failure {
    fn from(error: io::Error) -> Self {
        Failure::Failed(error.to_string())
    }
}

impl Extractor {
    pub fn new(no_backup: &Path, cache: &Path, native_libs: &Path) -> Self {
        Extractor {
            home: no_backup.join("runtime"),
            cache: cache.to_path_buf(),
            native_libs: native_libs.to_path_buf(),
            ready: Mutex::new(false),
            in_use: RwLock::new(()),
        }
    }

    /// Keeps solved player code between lookups, so it is not worked out again for every link.
    pub fn cache_dir(&self) -> PathBuf {
        self.cache.join("extractor")
    }

    fn versions(&self) -> PathBuf {
        self.home.join("yt-dlp")
    }

    /// Unpacks the programs on first use after an install or an app update.
    pub fn prepare(&self) -> io::Result<()> {
        let mut ready = self.ready.lock().unwrap_or_else(|e| e.into_inner());
        if *ready {
            return Ok(());
        }
        let archive = self.native_libs.join("libruntime.so");
        let stamp = fingerprint(&archive)?;
        let stamp_file = self.home.join("stamp");
        if fs::read_to_string(&stamp_file).ok().as_deref() != Some(&stamp) {
            let fresh = self.home.join("new");
            remove_dir(&fresh)?;
            fs::create_dir_all(&fresh)?;
            grabbit_pack::unpack(File::open(&archive)?, &fresh)?;
            for part in ["python", "ffmpeg"] {
                remove_dir(&self.home.join(part))?;
                fs::rename(fresh.join(part), self.home.join(part))?;
            }
            self.adopt(&fresh.join("yt-dlp"))?;
            self.adopt_from_first_release();
            remove_dir(&fresh)?;
            fs::write(stamp_file, stamp)?;
        }
        *ready = true;
        Ok(())
    }

    /// Moves an unpacked yt-dlp among the installed versions, under its version number.
    fn adopt(&self, unpacked: &Path) -> io::Result<()> {
        let version = version_of(unpacked).ok_or_else(|| io::Error::other("yt-dlp has no version"))?;
        let target = self.versions().join(version);
        if !target.exists() {
            fs::create_dir_all(self.versions())?;
            fs::rename(unpacked, target)?;
        }
        Ok(())
    }

    /// Version 1.0.0 kept its programs elsewhere. A newer yt-dlp found there is kept, the rest is freed.
    fn adopt_from_first_release(&self) {
        let Some(old) = self.home.parent().map(|dir| dir.join("youtubedl-android")) else { return };
        if !old.exists() {
            return;
        }
        let unpacked = self.home.join("old");
        let kept = remove_dir(&unpacked)
            .and_then(|_| File::open(old.join("yt-dlp/yt-dlp")))
            .and_then(|zip| unzip(zip, &unpacked))
            .and_then(|_| self.adopt(&unpacked));
        drop(kept);
        let _ = remove_dir(&unpacked);
        let _ = remove_dir(&old);
    }

    fn newest(&self) -> Option<PathBuf> {
        let mut found: Vec<PathBuf> = fs::read_dir(self.versions()).ok()?.flatten().map(|e| e.path()).collect();
        found.sort();
        found.pop()
    }

    fn python(&self) -> Command {
        let root = |part: &str| self.home.join(part).join("usr");
        let mut command = Command::new(self.native_libs.join("libpython.so"));
        let path = std::env::var("PATH").unwrap_or_default();
        command
            .env("LD_LIBRARY_PATH", format!("{}/lib:{}/lib", root("python").display(), root("ffmpeg").display()))
            .env("SSL_CERT_FILE", root("python").join("etc/tls/cert.pem"))
            .env("PATH", format!("{path}:{}", self.native_libs.display()))
            .env("PYTHONHOME", root("python"))
            .env("HOME", root("python"))
            .env("TMPDIR", &self.cache)
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped());
        #[cfg(unix)]
        std::os::unix::process::CommandExt::process_group(&mut command, 0);
        command
    }

    /// Runs yt-dlp and hands over each line it prints. Returns everything printed when `on_line` is not needed.
    pub fn run(&self, args: &[String], cancel: &Cancel, on_line: Option<&dyn Fn(&str)>) -> Result<String, Failure> {
        self.prepare()?;
        let _using = self.in_use.read().unwrap_or_else(|e| e.into_inner());
        let program = self.newest().ok_or_else(|| Failure::Failed("yt-dlp is missing".into()))?;
        let mut command = self.python();
        command
            .arg(program)
            .args(args)
            .arg("--js-runtimes")
            .arg(format!("quickjs:{}", self.native_libs.join("libqjs.so").display()))
            .arg("--ffmpeg-location")
            .arg(self.native_libs.join("libffmpeg.so"));
        execute(command, cancel, on_line)
    }

    pub fn warm_up(&self) -> Result<(), Failure> {
        self.prepare()?;
        let _using = self.in_use.read().unwrap_or_else(|e| e.into_inner());
        let Some(program) = self.newest() else { return Ok(()) };
        if program.join("yt_dlp/__pycache__").exists() {
            return Ok(());
        }
        let mut command = self.python();
        command.args(["-c", WARM_UP]).arg(program);
        execute(command, &Cancel::default(), None).map(drop)
    }

    /// True once a day, and right after a fresh install.
    pub fn update_due(&self) -> bool {
        fs::metadata(self.home.join("checked"))
            .and_then(|m| m.modified())
            .ok()
            .and_then(|at| SystemTime::now().duration_since(at).ok())
            .is_none_or(|age| age >= UPDATE_EVERY)
    }

    pub fn update(&self) -> Result<(), Failure> {
        self.prepare()?;
        #[derive(Deserialize)]
        struct Release {
            tag_name: String,
            assets: Vec<Asset>,
        }
        #[derive(Deserialize)]
        struct Asset {
            name: String,
            browser_download_url: String,
            #[serde(default)]
            digest: Option<String>,
        }
        let response = http::get(LATEST_RELEASE, "", None)?;
        if !response.is_success() {
            return Err(Failure::Failed(format!("Server returned {}", response.status)));
        }
        let release: Release = serde_json::from_slice(&response.read_up_to(MAX_UPDATE_BYTES)?).map_err(io::Error::from)?;
        let current = self.newest().and_then(|p| Some(p.file_name()?.to_string_lossy().into_owned())).unwrap_or_default();
        if release.tag_name > current {
            let asset = release.assets.iter().find(|a| a.name == "yt-dlp");
            let asset = asset.ok_or_else(|| Failure::Failed("The update has no program".into()))?;
            let response = http::get(&asset.browser_download_url, "", None)?;
            if !response.is_success() {
                return Err(Failure::Failed(format!("Server returned {}", response.status)));
            }
            let bytes = response.read_up_to(MAX_UPDATE_BYTES)?;
            let expected = asset.digest.as_deref().and_then(|d| d.strip_prefix("sha256:"));
            if expected.is_some_and(|sum| !sum.eq_ignore_ascii_case(&sha256(&bytes))) {
                return Err(Failure::Failed("The update was damaged on the way".into()));
            }
            let fresh = self.home.join("update");
            remove_dir(&fresh)?;
            unzip(io::Cursor::new(bytes), &fresh)?;
            // Only a version that starts on this phone replaces the working one
            let _using = self.in_use.read().unwrap_or_else(|e| e.into_inner());
            let mut command = self.python();
            command.args(["-c", WARM_UP]).arg(&fresh);
            execute(command, &Cancel::default(), None)?;
            self.adopt(&fresh)?;
            let _ = remove_dir(&fresh);
        }
        fs::write(self.home.join("checked"), "")?;
        self.remove_old_versions();
        Ok(())
    }

    fn remove_old_versions(&self) {
        // Skipped while something runs; the next update tries again
        let Ok(_alone) = self.in_use.try_write() else { return };
        let newest = self.newest();
        for entry in fs::read_dir(self.versions()).into_iter().flatten().flatten() {
            if Some(entry.path()) != newest {
                let _ = remove_dir(&entry.path());
            }
        }
    }
}

fn execute(mut command: Command, cancel: &Cancel, on_line: Option<&dyn Fn(&str)>) -> Result<String, Failure> {
    if cancel.is_set() {
        return Err(Failure::Cancelled);
    }
    let mut child = command.spawn()?;
    let pid = child.id();
    cancel.track(pid);
    let (stdout, stderr) = (child.stdout.take(), child.stderr.take());
    let errors = std::thread::spawn(move || {
        let mut bytes = Vec::new();
        if let Some(mut pipe) = stderr {
            let _ = pipe.read_to_end(&mut bytes);
        }
        String::from_utf8_lossy(&bytes).into_owned()
    });
    let mut output = Vec::new();
    if let Some(pipe) = stdout {
        let mut reader = BufReader::with_capacity(32 << 10, pipe);
        match on_line {
            None => {
                let _ = reader.read_to_end(&mut output);
            }
            Some(on_line) => {
                while reader.read_until(b'\n', &mut output).is_ok_and(|read| read > 0) {
                    on_line(String::from_utf8_lossy(&output).trim_end());
                    output.clear();
                }
            }
        }
    }
    let errors = errors.join().unwrap_or_default();
    cancel.untrack(pid);
    let status = child.wait()?;
    if cancel.is_set() {
        Err(Failure::Cancelled)
    } else if status.success() {
        Ok(String::from_utf8(output).unwrap_or_else(|e| String::from_utf8_lossy(e.as_bytes()).into_owned()))
    } else {
        Err(Failure::Failed(errors))
    }
}

/// Percent and bytes per second from a yt-dlp progress line.
pub fn parse_progress(line: &str) -> (Option<i32>, Option<i64>) {
    let percent = regex!(r"\[download\]\s+(\d+)(?:\.\d+)?%").captures(line).and_then(|c| c[1].parse().ok());
    let speed = regex!(r"(?i)\bat\s+~?\s*([0-9.]+)\s*(B|KiB|MiB|GiB|KB|MB|GB)/s").captures(line).and_then(|c| {
        let unit = match c[2].to_ascii_lowercase().as_str() {
            "kib" => 1024.0,
            "mib" => 1024.0 * 1024.0,
            "gib" => 1024.0 * 1024.0 * 1024.0,
            "kb" => 1e3,
            "mb" => 1e6,
            "gb" => 1e9,
            _ => 1.0,
        };
        c[1].parse::<f64>().ok().map(|value| (value * unit) as i64)
    });
    (percent, speed)
}

pub fn is_finishing(line: &str) -> bool {
    regex!(r"(?i)\[Merger\]|\[ExtractAudio\]|\[Metadata\]|\[Fixup").is_match(line)
}

pub fn sha256(bytes: &[u8]) -> String {
    digest::digest(&digest::SHA256, bytes).as_ref().iter().map(|b| format!("{b:02x}")).collect()
}

/// The end of the archive holds its size and checksum, so it changes whenever the contents do.
fn fingerprint(archive: &Path) -> io::Result<String> {
    let mut file = File::open(archive)?;
    let len = file.seek(SeekFrom::End(0))?;
    file.seek(SeekFrom::Start(len.saturating_sub(256)))?;
    let mut tail = Vec::new();
    file.read_to_end(&mut tail)?;
    Ok(format!("{len}-{}", &sha256(&tail)[..16]))
}

fn version_of(unpacked: &Path) -> Option<String> {
    let source = fs::read_to_string(unpacked.join("yt_dlp/version.py")).ok()?;
    regex!(r"__version__\s*=\s*'([0-9][0-9.]*)'").captures(&source).map(|c| c[1].to_string())
}

fn unzip(archive: impl Read + Seek, target: &Path) -> io::Result<()> {
    zip::ZipArchive::new(archive).and_then(|mut zip| zip.extract(target)).map_err(io::Error::other)
}

fn remove_dir(dir: &Path) -> io::Result<()> {
    match fs::remove_dir_all(dir) {
        Err(error) if error.kind() != io::ErrorKind::NotFound => Err(error),
        _ => Ok(()),
    }
}
