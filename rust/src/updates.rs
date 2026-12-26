//! Finds and fetches new versions of the app itself. Android checks the signature and installs them.

use crate::cancel::Cancel;
use crate::download::{self, Outcome};
use crate::{clock, http, links, regex};
use ring::digest::{Context, SHA256};
use serde::{Deserialize, Serialize};
use std::fs::{self, File};
use std::io::{self, Read};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicI32, Ordering};
use std::sync::Mutex;
use std::time::Duration;

const CHECK_EVERY_MS: i64 = 24 * 60 * 60 * 1000;
const MAX_FEED_BYTES: usize = 4 << 20;
const MAX_NOTES: usize = 6;
const TRIES: u32 = 4;
const RETRY_AFTER: Duration = Duration::from_millis(500);

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct Update {
    pub version: String,
    /// What is new, one point per entry.
    pub notes: Vec<String>,
    pub size_bytes: i64,
    pub size_label: String,
    /// The user chose "Later" for this version. It stays available, but no longer asks by itself.
    pub postponed: bool,
    url: String,
    sha256: String,
}

#[derive(Serialize, Deserialize, Default)]
#[serde(default)]
struct Stored {
    checked_at_ms: i64,
    update: Option<Update>,
}

pub struct Updater {
    feed: String,
    current: String,
    /// The processor types this phone runs, best first.
    abis: Vec<String>,
    file: PathBuf,
    folder: PathBuf,
    stored: Mutex<Stored>,
    percent: AtomicI32,
    running: Mutex<Option<Cancel>>,
}

#[derive(Deserialize)]
struct Release {
    tag_name: String,
    #[serde(default)]
    body: Option<String>,
    #[serde(default)]
    draft: bool,
    #[serde(default)]
    prerelease: bool,
    assets: Vec<Asset>,
}

#[derive(Deserialize)]
struct Asset {
    name: String,
    browser_download_url: String,
    #[serde(default)]
    size: i64,
    #[serde(default)]
    digest: Option<String>,
}

impl Updater {
    pub fn new(files: &Path, cache: &Path, feed: &str, current: &str, abis: &str) -> Self {
        let file = files.join("app_update.json");
        let folder = cache.join("update");
        let mut stored: Stored = fs::read(&file).ok().and_then(|raw| serde_json::from_slice(&raw).ok()).unwrap_or_default();
        // Nothing is left to do once that version runs
        if stored.update.as_ref().is_some_and(|update| !is_newer(&update.version, current)) {
            stored.update = None;
            let _ = fs::remove_dir_all(&folder);
        }
        Updater {
            feed: feed.into(),
            current: current.into(),
            abis: abis.split(',').map(str::to_string).collect(),
            file,
            folder,
            stored: Mutex::new(stored),
            percent: AtomicI32::new(0),
            running: Mutex::default(),
        }
    }

    pub fn available(&self) -> Option<Update> {
        self.stored.lock().unwrap().update.clone()
    }

    pub fn check_due(&self) -> bool {
        let age = clock::now_ms() - self.stored.lock().unwrap().checked_at_ms;
        !(0..CHECK_EVERY_MS).contains(&age)
    }

    /// Asks for the newest release.
    pub fn check(&self) -> io::Result<Option<Update>> {
        let response = http::get(&self.feed, "", None)?;
        if !response.is_success() {
            return Err(io::Error::other(format!("Server returned {}", response.status)));
        }
        let release: Release = serde_json::from_slice(&response.read_up_to(MAX_FEED_BYTES)?)?;
        let mut found = self.update_in(release);
        let mut stored = self.stored.lock().unwrap();
        if let (Some(new), Some(known)) = (&mut found, &stored.update) {
            new.postponed = known.postponed && known.version == new.version;
        }
        *stored = Stored { checked_at_ms: clock::now_ms(), update: found.clone() };
        self.save(&stored);
        Ok(found)
    }

    fn update_in(&self, release: Release) -> Option<Update> {
        let version = release.tag_name.trim_start_matches(['v', 'V']).to_string();
        if release.draft || release.prerelease || !is_newer(&version, &self.current) {
            return None;
        }
        let names = self.abis.iter().map(|abi| format!("Grabbit-{abi}.apk")).chain(["Grabbit.apk".to_string()]);
        let asset = names.into_iter().find_map(|name| release.assets.iter().find(|a| a.name == name))?;
        // Without a checksum there is no telling whether the file arrived whole
        let sha256 = asset.digest.as_deref()?.strip_prefix("sha256:")?.to_ascii_lowercase();
        Some(Update {
            version,
            notes: notes_in(release.body.as_deref().unwrap_or("")),
            size_bytes: asset.size,
            size_label: links::format_bytes(asset.size),
            postponed: false,
            url: asset.browser_download_url.clone(),
            sha256,
        })
    }

    pub fn postpone(&self) {
        let mut stored = self.stored.lock().unwrap();
        if let Some(update) = &mut stored.update {
            update.postponed = true;
        }
        self.save(&stored);
    }

    fn save(&self, stored: &Stored) {
        let tmp = self.file.with_extension("json.tmp");
        let _ = serde_json::to_vec(stored)
            .map_err(io::Error::from)
            .and_then(|raw| fs::write(&tmp, raw))
            .and_then(|_| fs::rename(&tmp, &self.file));
    }

    /// Fetches the new version and returns its file, or None when the user stopped it.
    /// An interrupted download goes on where it was.
    pub fn download(&self) -> io::Result<Option<PathBuf>> {
        let update = self.available().ok_or_else(|| io::Error::other("There is no update"))?;
        let cancel = Cancel::default();
        {
            let mut running = self.running.lock().unwrap();
            if running.is_some() {
                return Ok(None);
            }
            *running = Some(cancel.clone());
        }
        self.percent.store(0, Ordering::Relaxed);
        let result = self.fetch(&update, &cancel);
        *self.running.lock().unwrap() = None;
        result
    }

    fn fetch(&self, update: &Update, cancel: &Cancel) -> io::Result<Option<PathBuf>> {
        let name = format!("Grabbit-{}-{}", update.version.replace(|c: char| !c.is_ascii_alphanumeric() && c != '.', ""), &update.sha256[..update.sha256.len().min(12)]);
        let ready = self.folder.join(format!("{name}.apk"));
        if ready.exists() && sha256_of(&ready)? == update.sha256 {
            self.percent.store(100, Ordering::Relaxed);
            return Ok(Some(ready));
        }
        let part = self.folder.join(format!("{name}.part"));
        fs::create_dir_all(&self.folder)?;
        // Files of older versions are of no use any more
        for entry in fs::read_dir(&self.folder)?.flatten() {
            if !entry.file_name().to_string_lossy().starts_with(&format!("{name}.part")) {
                let _ = fs::remove_file(entry.path());
            }
        }
        let show = |progress: download::Progress| {
            let total = if progress.file.total > 0 { progress.file.total } else { update.size_bytes.max(0) as u64 };
            let percent = (progress.done * 100).checked_div(total).unwrap_or(0).min(99);
            self.percent.store(percent as i32, Ordering::Relaxed);
        };
        let request = download::Request { url: &update.url, referer: "", headers: &[], target: &part };
        let mut tries = 1;
        let outcome = loop {
            match download::download(&request, cancel, &show) {
                // Android keeps the network closed for a moment when the user returns from its settings
                Err(_) if tries < TRIES && !cancel.is_set() => std::thread::sleep(RETRY_AFTER * tries),
                outcome => break outcome?,
            }
            tries += 1;
        };
        match outcome {
            Outcome::Done(_) => {}
            Outcome::Cancelled => return Ok(None),
            Outcome::NotAFile => return Err(io::Error::other("The update is not there")),
        }
        if sha256_of(&part)? != update.sha256 {
            let _ = fs::remove_file(&part);
            return Err(io::Error::other("The update was damaged on the way"));
        }
        fs::rename(&part, &ready)?;
        self.percent.store(100, Ordering::Relaxed);
        Ok(Some(ready))
    }

    pub fn percent(&self) -> i32 {
        self.percent.load(Ordering::Relaxed)
    }

    pub fn cancel(&self) {
        if let Some(cancel) = &*self.running.lock().unwrap() {
            cancel.set();
        }
    }
}

/// Compares version numbers part by part, so 1.10.0 is newer than 1.9.2.
pub fn is_newer(version: &str, than: &str) -> bool {
    let parts = |text: &str| -> Option<Vec<u32>> { text.split('.').map(|part| part.parse().ok()).collect() };
    let (Some(mut new), Some(mut old)) = (parts(version), parts(than)) else { return false };
    let len = new.len().max(old.len());
    new.resize(len, 0);
    old.resize(len, 0);
    new > old
}

/// The first bullet points of the release notes, without their markup.
fn notes_in(body: &str) -> Vec<String> {
    let points = regex!(r"(?m)^\s*[-*]\s+(.+)$").captures_iter(body).map(|point| {
        let plain = regex!(r"\[([^\]]*)\]\([^)]*\)").replace_all(point[1].trim(), "$1").into_owned();
        plain.replace(['*', '`'], "")
    });
    points.filter(|point| !point.is_empty()).take(MAX_NOTES).collect()
}

fn sha256_of(file: &Path) -> io::Result<String> {
    let mut file = File::open(file)?;
    let mut sum = Context::new(&SHA256);
    let mut buffer = vec![0u8; 64 << 10];
    loop {
        let read = file.read(&mut buffer)?;
        if read == 0 {
            break;
        }
        sum.update(&buffer[..read]);
    }
    Ok(sum.finish().as_ref().iter().map(|b| format!("{b:02x}")).collect())
}
