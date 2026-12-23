//! Whole downloads against a small server on this computer that can be told to misbehave.

use grabbit_core::engine::{Engine, Host, MediaInfo};
use grabbit_core::extractor::Extractor;
use grabbit_core::models::Category;
use serde_json::Value;
use std::fs;
use std::io::{BufRead, BufReader, Write};
use std::net::{TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering::SeqCst};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

#[derive(Default)]
struct Server {
    port: u16,
    size: usize,
    ignore_ranges: bool,
    no_length: bool,
    /// Every answer stops after this many bytes until `cuts` is used up.
    cut_after: usize,
    cuts: AtomicUsize,
    max_connections: usize,
    open: AtomicUsize,
    slow: AtomicBool,
    sent: AtomicUsize,
}

fn byte(index: usize) -> u8 {
    (index ^ (index >> 8) ^ (index >> 16)) as u8
}

impl Server {
    fn start(mut self) -> Arc<Self> {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        self.port = listener.local_addr().unwrap().port();
        let server = Arc::new(self);
        let shared = server.clone();
        std::thread::spawn(move || {
            for stream in listener.incoming().flatten() {
                let server = shared.clone();
                std::thread::spawn(move || server.serve(stream));
            }
        });
        server
    }

    fn url(&self, name: &str) -> String {
        format!("http://localhost:{}/{name}", self.port)
    }

    fn serve(&self, mut stream: TcpStream) -> Option<()> {
        let mut reader = BufReader::new(stream.try_clone().ok()?);
        loop {
            let (mut path, mut range) = (String::new(), None);
            loop {
                let mut line = String::new();
                if reader.read_line(&mut line).ok()? == 0 {
                    return None;
                }
                let line = line.trim_end();
                if line.is_empty() {
                    break;
                }
                if let Some(rest) = line.strip_prefix("GET ") {
                    path = rest.split(' ').next()?.to_string();
                }
                if let Some(value) = line.to_ascii_lowercase().strip_prefix("range: bytes=") {
                    let (first, last) = value.split_once('-')?;
                    range = Some((first.parse::<usize>().ok()?, last.parse::<usize>().ok()));
                }
            }
            if path.starts_with("/page") {
                let html = "<html><title>Page</title><p>nothing here</p></html>";
                write!(stream, "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: {}\r\n\r\n{html}", html.len()).ok()?;
                continue;
            }
            let open = self.open.fetch_add(1, SeqCst) + 1;
            let done = self.answer(&mut stream, &path, range, open);
            self.open.fetch_sub(1, SeqCst);
            done?;
        }
    }

    fn answer(&self, stream: &mut TcpStream, path: &str, range: Option<(usize, Option<usize>)>, open: usize) -> Option<()> {
        if self.max_connections > 0 && open > self.max_connections {
            write!(stream, "HTTP/1.1 503 Busy\r\nContent-Length: 0\r\n\r\n").ok()?;
            return Some(());
        }
        let mime = if path.ends_with(".mp3") { "audio/mpeg" } else { "video/mp4" };
        let (first, last) = match range.filter(|_| !self.ignore_ranges) {
            Some((first, last)) => (first, last.unwrap_or(self.size - 1).min(self.size - 1)),
            None => (0, self.size - 1),
        };
        if first >= self.size {
            write!(stream, "HTTP/1.1 416 No\r\nContent-Length: 0\r\n\r\n").ok()?;
            return Some(());
        }
        let length = if self.no_length { String::new() } else { format!("Content-Length: {}\r\n", last + 1 - first) };
        if range.is_some() && !self.ignore_ranges {
            write!(stream, "HTTP/1.1 206 Partial\r\nContent-Range: bytes {first}-{last}/{}\r\n{length}Content-Type: {mime}\r\n\r\n", self.size).ok()?;
        } else {
            let close = if self.no_length { "Connection: close\r\n" } else { "" };
            write!(stream, "HTTP/1.1 200 OK\r\n{length}{close}Content-Type: {mime}\r\n\r\n").ok()?;
        }
        let body: Vec<u8> = (first..=last).map(byte).collect();
        for (index, block) in body.chunks(16 << 10).enumerate() {
            let cutting = self.cut_after > 0 && index * (16 << 10) >= self.cut_after;
            if cutting && self.cuts.try_update(SeqCst, SeqCst, |left| left.checked_sub(1)).is_ok() {
                let _ = stream.shutdown(std::net::Shutdown::Both);
                return None;
            }
            stream.write_all(block).ok()?;
            self.sent.fetch_add(block.len(), SeqCst);
            if self.slow.load(SeqCst) {
                std::thread::sleep(Duration::from_millis(10));
            }
        }
        if self.no_length {
            let _ = stream.shutdown(std::net::Shutdown::Both);
            return None;
        }
        Some(())
    }
}

#[derive(Default)]
struct Phone {
    unmetered: AtomicBool,
    state: Mutex<Value>,
    announced: Mutex<Vec<String>>,
}

struct FakeHost(Arc<Phone>);

impl Host for FakeHost {
    fn show(&self, json: &str, full: bool) {
        let shown: Value = serde_json::from_str(json).unwrap();
        let mut state = self.0.state.lock().unwrap();
        if full {
            *state = shown;
        } else {
            state["activeTransfers"] = shown;
        }
    }
    fn is_online(&self) -> bool {
        true
    }
    fn is_unmetered(&self) -> bool {
        self.0.unmetered.load(SeqCst)
    }
    fn render_page(&self, _: &str) -> Option<String> {
        None
    }
    fn inspect(&self, _: &Path) -> MediaInfo {
        MediaInfo::default()
    }
    fn cache_thumbnail(&self, _: &str, _: &str, _: &str) -> Option<String> {
        None
    }
    fn thumbnail_for_file(&self, _: &str, _: &Path, _: &str, _: &str) -> Option<String> {
        None
    }
    fn remove_thumbnail(&self, _: &str, _: &str) {}
    fn add_to_gallery(&self, _: &Path, name: &str, mime: &str, _: Category) -> Option<String> {
        Some(format!("content://{name}#{mime}"))
    }
    fn rename_in_gallery(&self, _: &str, _: &str) {}
    fn remove_from_gallery(&self, _: &str) {}
    fn announce_saved(&self, _: &str, title: &str, _: Category) {
        self.0.announced.lock().unwrap().push(title.into());
    }
}

struct App {
    engine: Arc<Engine>,
    phone: Arc<Phone>,
    dir: PathBuf,
}

impl App {
    fn new(name: &str) -> App {
        let dir = std::env::temp_dir().join(format!("grabbit-test-{}-{name}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        App::open(dir)
    }

    fn open(dir: PathBuf) -> App {
        let phone = Arc::new(Phone { unmetered: true.into(), ..Phone::default() });
        let extractor = Extractor::new(&dir, &dir.join("cache"), &dir.join("lib"));
        App { engine: Engine::new(Box::new(FakeHost(phone.clone())), &dir, extractor), phone, dir }
    }

    fn state(&self) -> Value {
        self.phone.state.lock().unwrap().clone()
    }

    fn transfer(&self) -> Value {
        self.state()["activeTransfers"][0].clone()
    }

    fn wait(&self, what: &str, ready: impl Fn(&Value) -> bool) -> Value {
        let start = Instant::now();
        loop {
            let state = self.state();
            if ready(&state) {
                return state;
            }
            assert!(start.elapsed() < Duration::from_secs(20), "waited too long for {what}: {state:#}");
            std::thread::sleep(Duration::from_millis(10));
        }
    }

    fn begin(&self, url: &str) -> bool {
        let found = self.engine.analyze(url);
        assert_eq!(found.error_message, None);
        let category = found.default_category.unwrap();
        let option = found.options_for(category)[0].id.clone();
        self.engine.start_download(&found, category, &option)
    }

    fn check_saved(&self, size: usize) -> Value {
        let state = self.wait("a saved file", |s| s["savedItems"].as_array().is_some_and(|i| !i.is_empty()));
        let item = state["savedItems"][0].clone();
        let bytes = fs::read(item["localFilePath"].as_str().unwrap()).unwrap();
        assert_eq!(bytes.len(), size);
        assert!(bytes.iter().enumerate().all(|(index, b)| *b == byte(index)), "the file is damaged");
        assert_eq!(state["activeTransfers"].as_array().unwrap().len(), 0);
        let left: Vec<_> = fs::read_dir(self.dir.join("vault/.staging")).unwrap().flatten().collect();
        assert!(left.is_empty(), "leftovers: {left:?}");
        item
    }
}

impl Drop for App {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.dir);
    }
}

const MB: usize = 1 << 20;

#[test]
fn big_files_arrive_whole() {
    let server = Server { size: 9 * MB + 123, ..Server::default() }.start();
    let app = App::new("big");
    assert!(app.begin(&server.url("family_trip.mp4")));
    let item = app.check_saved(9 * MB + 123);
    assert_eq!(item["title"], "Family Trip");
    assert_eq!(item["formatLabel"], "MP4");
    assert_eq!(item["mediaStoreUri"], "content://Family Trip.mp4#video/mp4");
    assert_eq!(*app.phone.announced.lock().unwrap(), ["Family Trip"]);
    assert!(server.sent.load(SeqCst) < 10 * MB, "no part may be fetched twice");
}

#[test]
fn small_files_arrive_whole() {
    let server = Server { size: 5000, ..Server::default() }.start();
    let app = App::new("small");
    app.begin(&server.url("song.mp3"));
    assert_eq!(app.check_saved(5000)["category"], "MUSIC");
}

#[test]
fn servers_without_ranges_or_sizes_work() {
    for no_length in [false, true] {
        let server = Server { size: 3 * MB, ignore_ranges: true, no_length, ..Server::default() }.start();
        let app = App::new(&format!("plain-{no_length}"));
        app.begin(&server.url("clip.mp4"));
        app.check_saved(3 * MB);
    }
}

#[test]
fn dropped_connections_are_picked_up_again() {
    let server = Server { size: 6 * MB, cut_after: 200 << 10, cuts: 9.into(), ..Server::default() }.start();
    let app = App::new("cuts");
    app.begin(&server.url("clip.mp4"));
    app.check_saved(6 * MB);
}

#[test]
fn servers_that_limit_connections_still_finish() {
    let server = Server { size: 8 * MB, max_connections: 2, ..Server::default() }.start();
    let app = App::new("limited");
    app.begin(&server.url("clip.mp4"));
    app.check_saved(8 * MB);
}

#[test]
fn pausing_keeps_what_is_there() {
    let server = Server { size: 12 * MB, slow: true.into(), ..Server::default() }.start();
    let app = App::new("pause");
    app.begin(&server.url("clip.mp4"));
    app.wait("progress", |s| s["activeTransfers"][0]["progressPercent"].as_i64() >= Some(20));
    let id = app.transfer()["id"].as_str().unwrap().to_string();
    for _ in 0..3 {
        assert!(app.engine.toggle(&id)); // pause
        assert_eq!(app.transfer()["status"], "PAUSED");
        assert!(app.engine.toggle(&id)); // and straight on
    }
    app.engine.toggle(&id);
    std::thread::sleep(Duration::from_millis(400));
    let sent = server.sent.load(SeqCst);
    let paused = app.transfer();
    std::thread::sleep(Duration::from_millis(400));
    assert_eq!(server.sent.load(SeqCst), sent, "still downloading while paused");
    assert_eq!(app.transfer(), paused);
    assert!(paused["statusText"].as_str().unwrap().contains("Paused ("));

    server.slow.store(false, SeqCst);
    app.engine.toggle(&id);
    app.check_saved(12 * MB);
    assert!(server.sent.load(SeqCst) < 17 * MB, "resuming started over: {}", server.sent.load(SeqCst));
}

#[test]
fn a_closed_app_can_resume_later() {
    let server = Server { size: 6 * MB, slow: true.into(), ..Server::default() }.start();
    let app = App::new("restart");
    app.begin(&server.url("clip.mp4"));
    app.wait("progress", |s| s["activeTransfers"][0]["progressPercent"].as_i64() >= Some(20));
    app.engine.pause_all();
    std::thread::sleep(Duration::from_millis(300));
    server.slow.store(false, SeqCst);
    let app = App::open(app.dir.clone());
    let transfer = app.transfer();
    assert_eq!(transfer["status"], "PAUSED");
    app.engine.toggle(transfer["id"].as_str().unwrap());
    app.check_saved(6 * MB);
}

#[test]
fn cancelling_leaves_nothing_behind() {
    let server = Server { size: 12 * MB, slow: true.into(), ..Server::default() }.start();
    let app = App::new("cancel");
    app.begin(&server.url("clip.mp4"));
    app.wait("progress", |s| s["activeTransfers"][0]["progressPercent"].as_i64() >= Some(5));
    app.engine.cancel(app.transfer()["id"].as_str().unwrap());
    std::thread::sleep(Duration::from_millis(500));
    assert_eq!(app.state()["activeTransfers"].as_array().unwrap().len(), 0);
    assert_eq!(app.state()["savedItems"].as_array().unwrap().len(), 0);
    let left: Vec<_> = fs::read_dir(app.dir.join("vault/.staging")).unwrap().flatten().collect();
    assert!(left.is_empty(), "leftovers: {left:?}");
}

#[test]
fn downloads_wait_for_wifi() {
    let server = Server { size: 2 * MB, ..Server::default() }.start();
    let app = App::new("wifi");
    app.phone.unmetered.store(false, SeqCst);
    assert!(!app.begin(&server.url("clip.mp4")));
    assert_eq!(app.transfer()["statusText"], "Waiting for Wi-Fi");
    app.engine.network_changed();
    assert_eq!(app.transfer()["status"], "PAUSED");
    app.phone.unmetered.store(true, SeqCst);
    app.engine.network_changed();
    app.check_saved(2 * MB);
}

#[test]
fn a_page_instead_of_a_file_fails_clearly() {
    let server = Server { size: 10, ..Server::default() }.start();
    let app = App::new("page");
    let found = app.engine.analyze(&server.url("page"));
    assert_eq!(found.error_message.as_deref(), Some("No downloadable video, audio, or image found at this link."));
}

#[test]
fn equal_titles_get_their_own_files_and_can_be_renamed_and_deleted() {
    let server = Server { size: 40_000, ..Server::default() }.start();
    let app = App::new("names");
    let found = app.engine.analyze(&server.url("clip.mp4"));
    for _ in 0..4 {
        app.engine.start_download(&found, Category::Video, "video_direct");
    }
    let state = app.wait("four files", |s| s["savedItems"].as_array().is_some_and(|i| i.len() == 4));
    let mut paths: Vec<_> = state["savedItems"].as_array().unwrap().iter().map(|i| i["localFilePath"].to_string()).collect();
    paths.sort();
    paths.dedup();
    assert_eq!(paths.len(), 4);

    let id = state["savedItems"][0]["id"].as_str().unwrap();
    app.engine.rename(id, "  New: name  ");
    let item = app.state()["savedItems"][0].clone();
    assert_eq!(item["title"], "New: name");
    let path = PathBuf::from(item["localFilePath"].as_str().unwrap());
    assert!(path.ends_with("New name.mp4") && path.exists());
    app.engine.delete(id);
    assert!(!path.exists());
    assert_eq!(app.state()["savedItems"].as_array().unwrap().len(), 3);
}
