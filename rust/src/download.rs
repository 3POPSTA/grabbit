//! Direct file downloads. Files are fetched as many small ranges over several connections and written
//! straight into place, so there is no joining step and a slow connection cannot hold up the end.

use crate::cancel::Cancel;
use crate::{http, links};
use std::fs::{self, File, OpenOptions};
use std::io::{self, Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant};

const PARALLEL_THRESHOLD: u64 = 1 << 20;
const MIN_SEGMENT: u64 = 512 << 10;
const MAX_SEGMENT: u64 = 8 << 20;
const BUFFER: usize = 64 << 10;
const PROGRESS_EVERY: Duration = Duration::from_millis(150);
const SAVE_MAP_EVERY: Duration = Duration::from_millis(1000);
const SPEED_WINDOW: Duration = Duration::from_millis(600);
const TRIES_PER_SEGMENT: usize = 4;
const TRIES: usize = 4;
/// A failure that took longer than this was a wait that ran out. Waiting again would only hold up the queue.
const QUICK_FAILURE: Duration = Duration::from_secs(5);

pub struct Request<'a> {
    pub url: &'a str,
    pub referer: &'a str,
    pub headers: &'a [(String, String)],
    pub target: &'a Path,
}

#[derive(Clone, Debug, Default)]
pub struct FileInfo {
    pub total: u64,
    pub content_type: String,
    pub disposition: Option<String>,
}

pub struct Progress<'a> {
    pub done: u64,
    pub speed: u64,
    pub file: &'a FileInfo,
}

#[derive(Debug)]
pub enum Outcome {
    Done(FileInfo),
    /// The address is a page or a stream list, not a file.
    NotAFile,
    Cancelled,
}

type OnProgress<'a> = &'a (dyn Fn(Progress) + Sync);

pub fn download(request: &Request, cancel: &Cancel, on_progress: OnProgress) -> io::Result<Outcome> {
    let owned_referer;
    let referer = if request.referer.is_empty() {
        owned_referer = links::origin_referer(request.url);
        &owned_referer
    } else {
        request.referer
    };
    let probe = keep_trying(request, cancel, || http::get_with(request.url, referer, Some((0, Some(0))), request.headers))?;
    let mime = probe.content_type();
    if is_page_or_playlist(&mime) {
        return Ok(Outcome::NotAFile);
    }
    let map_path = map_path(request.target);
    let partial = fs::metadata(request.target).map(|m| m.len()).unwrap_or(0);
    // 416 is how some servers answer a range request for an empty or oddly served file
    if !probe.is_success() && probe.status != 416 {
        return Err(status_error(probe.status));
    }
    let info = FileInfo {
        total: probe.full_size().max(0) as u64,
        content_type: mime,
        disposition: probe.header("Content-Disposition").map(str::to_string),
    };
    let ranged = probe.status == 206 && info.total >= PARALLEL_THRESHOLD;
    let url = probe.url.clone();
    probe.finish();
    if cancel.is_set() {
        return Ok(Outcome::Cancelled);
    }

    let map = SegmentMap::load(&map_path, info.total);
    if ranged && (map.is_some() || partial == 0) {
        let map = map.unwrap_or_else(|| SegmentMap::new(info.total));
        let job = Job { url: &url, referer, headers: request.headers, target: request.target, info: &info, cancel, on_progress };
        match job.run(map, &map_path) {
            Err(error) if error.kind() == io::ErrorKind::Unsupported => {} // ranges are not honoured after all
            other => return other,
        }
    }
    if map_path.exists() {
        // The file has gaps, so it cannot be continued as a single stream
        let _ = fs::remove_file(request.target);
        let _ = fs::remove_file(&map_path);
    }
    keep_trying(request, cancel, || single_stream(request, referer, cancel, on_progress))
}

/// Repeats what a dropped connection interrupted. Tries count only while the file does not grow.
fn keep_trying<T>(request: &Request, cancel: &Cancel, step: impl Fn() -> io::Result<T>) -> io::Result<T> {
    let size = || fs::metadata(request.target).map(|m| m.len()).unwrap_or(0);
    let (mut tries, mut best) = (0, size());
    loop {
        let started = Instant::now();
        let error = match step() {
            Err(error) if http::is_network(&error) && !cancel.is_set() => error,
            other => return other,
        };
        let now = size();
        if now > best {
            (tries, best) = (0, now);
        } else if started.elapsed() > QUICK_FAILURE {
            return Err(error);
        }
        tries += 1;
        if tries >= TRIES {
            return Err(error);
        }
        cancel.sleep(Duration::from_millis(300 * tries as u64));
    }
}

fn map_path(target: &Path) -> PathBuf {
    let mut name = target.file_name().unwrap_or_default().to_os_string();
    name.push(".meta");
    target.with_file_name(name)
}

fn is_page_or_playlist(mime: &str) -> bool {
    ["text/html", "mpegurl", "dash+xml"].iter().any(|kind| mime.contains(kind))
}

fn status_error(status: u16) -> io::Error {
    io::Error::other(format!("Server returned {status}"))
}

/// How much of each segment is on disk. Stored next to the file so a paused download can continue.
struct SegmentMap {
    total: u64,
    size: u64,
    done: Vec<AtomicU64>,
}

impl SegmentMap {
    fn new(total: u64) -> Self {
        let size = (total / 32).clamp(MIN_SEGMENT, MAX_SEGMENT);
        SegmentMap { total, size, done: (0..total.div_ceil(size)).map(|_| AtomicU64::new(0)).collect() }
    }

    fn load(path: &Path, total: u64) -> Option<Self> {
        let text = fs::read_to_string(path).ok()?;
        let mut numbers = text.split_ascii_whitespace().map(str::parse::<u64>);
        let (stored_total, size) = (numbers.next()?.ok()?, numbers.next()?.ok()?);
        let done: Vec<u64> = numbers.collect::<Result<_, _>>().ok()?;
        if stored_total != total || total == 0 || size == 0 || done.len() as u64 != total.div_ceil(size) {
            return None;
        }
        let map = SegmentMap { total, size, done: done.into_iter().map(AtomicU64::new).collect() };
        (0..map.done.len()).all(|i| map.done[i].load(Ordering::Relaxed) <= map.len(i)).then_some(map)
    }

    fn save(&self, path: &Path) -> io::Result<()> {
        let mut text = format!("{} {}", self.total, self.size);
        for done in &self.done {
            text.push(' ');
            text.push_str(&done.load(Ordering::Acquire).to_string());
        }
        let tmp = path.with_extension("tmp");
        fs::write(&tmp, text)?;
        fs::rename(tmp, path)
    }

    fn len(&self, index: usize) -> u64 {
        self.size.min(self.total - index as u64 * self.size)
    }

    fn total_done(&self) -> u64 {
        self.done.iter().map(|d| d.load(Ordering::Relaxed)).sum()
    }
}

struct Job<'a> {
    url: &'a str,
    referer: &'a str,
    headers: &'a [(String, String)],
    target: &'a Path,
    info: &'a FileInfo,
    cancel: &'a Cancel,
    on_progress: OnProgress<'a>,
}

impl Job<'_> {
    fn run(&self, map: SegmentMap, map_path: &Path) -> io::Result<Outcome> {
        OpenOptions::new().create(true).write(true).truncate(false).open(self.target)?.set_len(map.total)?;
        map.save(map_path)?;

        let waiting: Mutex<Vec<(usize, usize)>> = Mutex::new(
            (0..map.done.len()).rev().filter(|i| map.done[*i].load(Ordering::Relaxed) < map.len(*i)).map(|i| (i, 0)).collect(),
        );
        let connections = match map.total {
            0..=0x7F_FFFF => 4,          // under 8 MB
            0x80_0000..=0x3FF_FFFF => 6, // under 64 MB
            _ => 8,
        }
        .min(waiting.lock().unwrap().len());
        let running = AtomicUsize::new(connections);
        let failed = AtomicBool::new(false);
        let failure: Mutex<Option<io::Error>> = Mutex::new(None);

        std::thread::scope(|scope| {
            for _ in 0..connections {
                scope.spawn(|| {
                    while !self.cancel.is_set() && !failed.load(Ordering::Acquire) {
                        let Some((index, tries)) = waiting.lock().unwrap().pop() else { break };
                        let before = map.done[index].load(Ordering::Relaxed);
                        let Err(error) = self.fetch(&map, index, &failed) else { continue };
                        if self.cancel.is_set() {
                            break;
                        }
                        let moved = map.done[index].load(Ordering::Relaxed) > before;
                        let tries = if moved { 1 } else { tries + 1 };
                        let fatal = matches!(error.kind(), io::ErrorKind::Unsupported | io::ErrorKind::StorageFull);
                        if fatal || tries >= TRIES_PER_SEGMENT {
                            failure.lock().unwrap().get_or_insert(error);
                            failed.store(true, Ordering::Release);
                            break;
                        }
                        waiting.lock().unwrap().push((index, tries));
                        // A server that limits connections gets fewer of them instead of a failed download
                        if tries >= 2 && running.load(Ordering::Acquire) > 1 && running.fetch_sub(1, Ordering::AcqRel) > 1 {
                            return;
                        }
                        self.cancel.sleep(Duration::from_millis(300 * tries as u64));
                    }
                    running.fetch_sub(1, Ordering::AcqRel);
                    self.cancel.wake(); // the loop below may stop waiting
                });
            }

            let mut meter = Meter::new(map.total_done());
            let mut saved = Instant::now();
            while running.load(Ordering::Acquire) > 0 {
                self.cancel.sleep_or(PROGRESS_EVERY, || running.load(Ordering::Acquire) == 0);
                let done = map.total_done();
                if self.cancel.is_set() {
                    // Stop drawing progress; the workers notice on their own
                    std::thread::sleep(Duration::from_millis(20));
                    continue;
                }
                (self.on_progress)(Progress { done, speed: meter.update(done), file: self.info });
                if saved.elapsed() >= SAVE_MAP_EVERY {
                    let _ = map.save(map_path);
                    saved = Instant::now();
                }
            }
        });

        map.save(map_path)?;
        if let Some(error) = failure.into_inner().unwrap() {
            return Err(error);
        }
        if map.total_done() < map.total {
            return if self.cancel.is_set() {
                Ok(Outcome::Cancelled)
            } else {
                Err(io::Error::new(io::ErrorKind::UnexpectedEof, "network connection ended early"))
            };
        }
        let _ = fs::remove_file(map_path);
        Ok(Outcome::Done(self.info.clone()))
    }

    fn fetch(&self, map: &SegmentMap, index: usize, failed: &AtomicBool) -> io::Result<()> {
        let mut done = map.done[index].load(Ordering::Relaxed);
        let start = index as u64 * map.size + done;
        let end = index as u64 * map.size + map.len(index) - 1;
        let response = http::get_with(self.url, self.referer, Some((start, Some(end))), self.headers)?;
        match response.status {
            206 => {
                let expected = format!("bytes {start}-");
                if response.header("Content-Range").is_some_and(|range| !range.starts_with(&expected)) {
                    return Err(io::Error::new(io::ErrorKind::Unsupported, "wrong range"));
                }
                if response.full_size() as u64 != map.total {
                    return Err(io::Error::new(io::ErrorKind::Unsupported, "the file changed"));
                }
            }
            200 => return Err(io::Error::new(io::ErrorKind::Unsupported, "ranges ignored")),
            status => return Err(status_error(status)),
        }
        let mut file = OpenOptions::new().write(true).open(self.target)?;
        file.seek(SeekFrom::Start(start))?;
        let mut reader = response.into_reader().take(end + 1 - start);
        let mut buffer = vec![0u8; BUFFER];
        while done < map.len(index) {
            let read = reader.read(&mut buffer)?;
            if self.cancel.is_set() || failed.load(Ordering::Relaxed) {
                return Ok(());
            }
            if read == 0 {
                return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "network connection ended early"));
            }
            file.write_all(&buffer[..read])?;
            done += read as u64;
            map.done[index].store(done, Ordering::Release);
        }
        // Reading to the very end lets the connection be used for the next segment
        let _ = reader.into_inner().read(&mut buffer[..1]);
        Ok(())
    }
}

fn single_stream(request: &Request, referer: &str, cancel: &Cancel, on_progress: OnProgress) -> io::Result<Outcome> {
    let existing = fs::metadata(request.target).map(|m| m.len()).unwrap_or(0);
    let range = (existing > 0).then_some((existing, None));
    let mut response = http::get_with(request.url, referer, range, request.headers)?;
    if response.status == 416 && existing > 0 {
        // Nothing left to send for that offset: start again so the result is certain to be whole
        response = http::get_with(request.url, referer, None, request.headers)?;
    }
    let mime = response.content_type();
    if is_page_or_playlist(&mime) {
        return Ok(Outcome::NotAFile);
    }
    if !response.is_success() {
        return Err(status_error(response.status));
    }
    let resumed = response.status == 206 && existing > 0;
    let mut done = if resumed { existing } else { 0 };
    let expected = response.content_length().map(|len| done + len);
    let info = FileInfo {
        total: expected.unwrap_or(0),
        content_type: mime,
        disposition: response.header("Content-Disposition").map(str::to_string),
    };
    let mut file = if resumed {
        OpenOptions::new().append(true).open(request.target)?
    } else {
        File::create(request.target)?
    };
    let mut reader = response.into_reader();
    let mut buffer = vec![0u8; BUFFER];
    let mut meter = Meter::new(done);
    let mut reported: Option<Instant> = None;
    loop {
        let read = reader.read(&mut buffer)?;
        if cancel.is_set() {
            return Ok(Outcome::Cancelled);
        }
        if read == 0 {
            break;
        }
        file.write_all(&buffer[..read])?;
        done += read as u64;
        if reported.is_none_or(|at| at.elapsed() >= PROGRESS_EVERY) {
            reported = Some(Instant::now());
            on_progress(Progress { done, speed: meter.update(done), file: &info });
        }
    }
    if expected.is_some_and(|total| done < total) {
        return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "network connection ended early"));
    }
    Ok(Outcome::Done(FileInfo { total: done, ..info }))
}

struct Meter {
    at: Instant,
    bytes: u64,
    speed: u64,
}

impl Meter {
    fn new(bytes: u64) -> Self {
        Meter { at: Instant::now(), bytes, speed: 0 }
    }

    fn update(&mut self, done: u64) -> u64 {
        let elapsed = self.at.elapsed();
        if elapsed >= SPEED_WINDOW {
            self.speed = (done.saturating_sub(self.bytes) as f64 / elapsed.as_secs_f64()) as u64;
            self.at = Instant::now();
            self.bytes = done;
        }
        self.speed
    }
}
