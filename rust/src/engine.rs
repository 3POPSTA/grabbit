//! Owns the list of downloads and saved files, and runs every download from start to finish.

use crate::analyzer::{part_file, Analyzer};
use crate::cancel::Cancel;
use crate::download::{self, Outcome, Progress};
use crate::extractor::{self, Extractor, Failure};
use crate::info::{self, Info};
use crate::models::*;
use crate::statuses::{self, Entry};
use crate::{clock, http, links, scraper};
use serde::Deserialize;
use std::collections::{HashMap, VecDeque};
use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Condvar, Mutex, MutexGuard};
use std::time::{Duration, Instant, SystemTime};

const PERSIST_EVERY: Duration = Duration::from_millis(2500);
const SHOW_EVERY: Duration = Duration::from_millis(120);
/// Each one already uses several connections. More at once would only slow each other down and fill the memory.
const DOWNLOADS_AT_ONCE: usize = 3;
const INFO_IS_FRESH: Duration = Duration::from_secs(10 * 60);
const NOT_FOUND: &str = "No media file was saved from this link";

/// What only Android itself can do. Calls come from the engine's own threads.
/// `show` must not call back into the engine.
pub trait Host: Send + Sync + 'static {
    /// `full` is false when only the running downloads are included.
    fn show(&self, state_json: &str, full: bool);
    fn is_online(&self) -> bool;
    fn is_unmetered(&self) -> bool;
    fn render_page(&self, url: &str) -> Option<String>;
    fn inspect(&self, path: &Path) -> MediaInfo;
    fn cache_thumbnail(&self, id: &str, url: &str, fallback_url: &str) -> Option<String>;
    fn thumbnail_for_file(&self, id: &str, path: &Path, url: &str, source_url: &str) -> Option<String>;
    fn remove_thumbnail(&self, id: &str, path: &str);
    fn add_to_gallery(&self, path: &Path, name: &str, mime: &str, category: Category) -> Option<String>;
    fn rename_in_gallery(&self, uri: &str, name: &str);
    fn remove_from_gallery(&self, uri: &str);
    fn announce_saved(&self, id: &str, title: &str, category: Category);
    /// What is in a folder the user gave access to. An empty `folder` is the chosen folder itself.
    fn list_folder(&self, tree: &str, folder: &str) -> Option<Vec<Entry>>;
    fn open_document(&self, uri: &str) -> Option<fs::File>;
}

/// What the phone's own media reader says about a finished file.
#[derive(Deserialize, Default, Debug)]
#[serde(rename_all = "camelCase", default)]
pub struct MediaInfo {
    pub duration_seconds: i32,
    pub resolution: String,
    pub title: Option<String>,
}

/// Downloads take turns in the order they were started.
#[derive(Default)]
struct Queue {
    waiting: VecDeque<String>,
    running: usize,
}

struct Job {
    cancel: Cancel,
    finished: Arc<(Mutex<bool>, Condvar)>,
}

pub struct Engine {
    host: Box<dyn Host>,
    pub extractor: Arc<Extractor>,
    analyzer: Analyzer,
    vault: PathBuf,
    state_file: PathBuf,
    state: Mutex<AppState>,
    /// Taken before the state is let go, so screens and the disk see changes in the order they were made.
    screen: Mutex<()>,
    disk: Mutex<()>,
    /// When the list was last stored. Every write holds all downloads, so they share one clock.
    persisted: Mutex<Instant>,
    jobs: Mutex<HashMap<String, Job>>,
    queue: Mutex<Queue>,
}

/// One run of one download. Changes nothing once it was paused, cancelled or replaced.
struct Run<'a> {
    engine: &'a Arc<Engine>,
    item: Transfer,
    stage: PathBuf,
    cancel: Cancel,
}

enum Stop {
    /// Paused or cancelled: whoever did that already updated the list.
    Quietly,
    Failed(String),
}

impl From<io::Error> for Stop {
    fn from(error: io::Error) -> Self {
        Stop::Failed(error.to_string())
    }
}

impl From<Failure> for Stop {
    fn from(failure: Failure) -> Self {
        match failure {
            Failure::Cancelled => Stop::Quietly,
            Failure::Failed(message) => Stop::Failed(message),
        }
    }
}

impl Engine {
    pub fn new(host: Box<dyn Host>, files: &Path, extractor: Extractor) -> Arc<Self> {
        let vault = files.join("vault");
        let extractor = Arc::new(extractor);
        let state_file = files.join("grabbit_state.json");
        let _ = fs::create_dir_all(vault.join(".staging"));
        let _ = fs::create_dir_all(vault.join(".thumbs"));
        // Previews are only useful while the picker is open
        for entry in fs::read_dir(vault.join(".thumbs")).into_iter().flatten().flatten() {
            if entry.file_name().to_string_lossy().starts_with("preview_") {
                let _ = fs::remove_file(entry.path());
            }
        }
        let (state, changed) = load_state(&state_file);
        let engine = Arc::new(Engine {
            host,
            analyzer: Analyzer::new(extractor.clone(), vault.join(".staging/info_cache")),
            extractor,
            state: Mutex::new(state),
            vault,
            state_file,
            screen: Mutex::new(()),
            disk: Mutex::new(()),
            persisted: Mutex::new(Instant::now()),
            jobs: Mutex::default(),
            queue: Mutex::default(),
        });
        // Runs while the app starts: what was just read is only written back when something in it changed
        engine.publish(engine.lock(), true, changed);
        engine
    }

    fn lock(&self) -> MutexGuard<'_, AppState> {
        self.state.lock().unwrap_or_else(|e| e.into_inner())
    }

    /// Changes anything, shows it and stores it.
    fn change<T>(&self, edit: impl FnOnce(&mut AppState) -> T) -> T {
        let mut state = self.lock();
        let result = edit(&mut state);
        self.publish(state, true, true);
        result
    }

    /// Like `change`, for edits that leave settings and saved files alone. The app then keeps the library it has
    /// instead of reading all of it again.
    fn change_transfers<T>(&self, edit: impl FnOnce(&mut Vec<Transfer>) -> T) -> T {
        let mut state = self.lock();
        let result = edit(&mut state.active_transfers);
        self.publish(state, false, true);
        result
    }

    /// True once per interval, for whichever download asks first.
    fn persist_due(&self) -> bool {
        let mut persisted = self.persisted.lock().unwrap_or_else(|e| e.into_inner());
        let due = persisted.elapsed() >= PERSIST_EVERY;
        if due {
            *persisted = Instant::now();
        }
        due
    }

    fn publish(&self, state: MutexGuard<'_, AppState>, full: bool, persist: bool) {
        let transfers: Vec<TransferView> = state.active_transfers.iter().map(TransferView::from).collect();
        let shown = if full {
            serde_json::to_string(&StateView {
                settings: &state.settings,
                saved_items: &state.saved_items,
                active_transfers: transfers,
            })
        } else {
            serde_json::to_string(&transfers)
        }
        .unwrap_or_default();
        let stored = persist.then(|| serde_json::to_vec(&*state).unwrap_or_default());
        let screen = self.screen.lock().unwrap_or_else(|e| e.into_inner());
        let disk = stored.is_some().then(|| self.disk.lock().unwrap_or_else(|e| e.into_inner()));
        drop(state);
        self.host.show(&shown, full);
        drop(screen);
        if let (Some(stored), Some(_disk)) = (stored, disk) {
            let tmp = self.state_file.with_extension("json.tmp");
            let _ = fs::write(&tmp, stored).and_then(|_| fs::rename(&tmp, &self.state_file));
        }
    }

    pub fn analyze(&self, url: &str) -> Analysis {
        let mut found = self.analyzer.analyze(url, &*self.host);
        if found.error_message.is_some() && !self.host.is_online() {
            found.error_message = Some("No internet connection".into());
        }
        let quality = self.lock().settings.video_quality;
        found.with_defaults(quality)
    }

    pub fn keep_lookups(&self, urls: &[&str]) {
        self.analyzer.keep_only(urls);
    }

    /// Gets the programs ready ahead of the first link, and checks once a day for a newer extractor.
    pub fn prepare_in_background(&self) {
        let _ = self.extractor.warm_up();
        if !self.extractor.update_due() {
            return;
        }
        for _ in 0..30 {
            let busy = self.analyzer.is_busy() || self.lock().active_transfers.iter().any(|t| t.status == Status::Active);
            if !busy && self.host.is_online() {
                let _ = self.extractor.update();
                return;
            }
            std::thread::sleep(Duration::from_secs(60));
        }
    }

    /// Returns false when the download waits for Wi-Fi.
    pub fn start_download(self: &Arc<Self>, analysis: &Analysis, category: Category, option_id: &str) -> bool {
        self.start_downloads(&[Choice { analysis: analysis.clone(), category, option_id: option_id.into() }])
    }

    /// Starts everything the user picked. They are saved in the given order, and listed with the first on top.
    pub fn start_downloads(self: &Arc<Self>, choices: &[Choice]) -> bool {
        let waiting = self.must_wait_for_wifi();
        let transfers: Vec<Transfer> = choices.iter().filter_map(|choice| self.transfer_for(choice, waiting)).collect();
        if transfers.is_empty() {
            return true;
        }
        let ids: Vec<String> = transfers.iter().map(|t| t.id.clone()).collect();
        self.change_transfers(|list| {
            list.splice(0..0, transfers);
        });
        if !waiting {
            self.launch(ids);
        }
        !waiting
    }

    fn transfer_for(&self, choice: &Choice, waiting: bool) -> Option<Transfer> {
        let Choice { analysis, category, option_id } = choice;
        let option = analysis.options_for(*category).iter().find(|o| o.id == *option_id)?;
        let requested = links::normalize(&analysis.url);
        let source = if analysis.resolved_url.trim().is_empty() { &requested } else { &analysis.resolved_url };
        let has_page_media = !analysis.scraped_media_url.trim().is_empty();
        let picked = !option.direct_download_url.is_empty();
        let direct = if picked {
            option.direct_download_url.clone()
        } else if analysis.is_direct_file {
            analysis.direct_file_url.clone()
        } else if has_page_media && !analysis.scraped_is_manifest {
            analysis.scraped_media_url.clone()
        } else {
            String::new()
        };
        Some(Transfer {
            id: new_id(),
            title: if analysis.title.trim().is_empty() {
                links::friendly_title(source, "", None)
            } else {
                analysis.title.clone()
            },
            source_url: source.clone(),
            category: option.category,
            video_quality: self.lock().settings.video_quality,
            progress_percent: 0,
            downloaded_bytes: 0,
            total_bytes: 0,
            eta_seconds: -1,
            status: if waiting { Status::Paused } else { Status::Active },
            status_phase: (!waiting).then(|| PREPARING.into()),
            waiting_for_wifi: waiting,
            local_file_path: String::new(),
            thumbnail_url: if analysis.thumbnail_url.trim().is_empty() {
                links::quick_thumbnail(&requested)
            } else {
                analysis.thumbnail_url.clone()
            },
            thumbnail_path: String::new(),
            quality_label: option.short_badge.clone(),
            speed_bytes_per_sec: 0,
            audio_format: option.audio_format,
            max_short_side: option.max_short_side,
            format_id: option.format_id.clone(),
            has_audio_track: option.has_audio_track,
            extraction_url: if has_page_media && analysis.scraped_is_manifest {
                analysis.scraped_media_url.clone()
            } else {
                String::new()
            },
            referer_url: if !analysis.scraped_referer.trim().is_empty() {
                analysis.scraped_referer.clone()
            } else if picked {
                links::origin_referer(source)
            } else {
                String::new()
            },
            info_json_path: if has_page_media { String::new() } else { analysis.info_json_path.clone() },
            error_message: None,
            created_at_ms: clock::now_ms(),
            direct_as_is: picked || option.category == Category::Image,
            direct_media_url: direct,
            part: analysis.part,
        })
    }

    fn must_wait_for_wifi(&self) -> bool {
        let wifi_only = self.lock().settings.wifi_only;
        wifi_only && !self.host.is_unmetered()
    }

    /// Returns false when resuming has to wait for Wi-Fi.
    pub fn toggle(self: &Arc<Self>, id: &str) -> bool {
        let Some(status) = self.lock().active_transfers.iter().find(|t| t.id == id).map(|t| t.status) else { return true };
        if status == Status::Active {
            self.stop_job(id);
            self.edit(id, |t| {
                t.status = Status::Paused;
                t.waiting_for_wifi = false;
                t.status_phase = None;
            });
            return true;
        }
        let waiting = self.must_wait_for_wifi();
        self.edit(id, |t| {
            t.error_message = None;
            t.waiting_for_wifi = waiting;
            t.status = if waiting { Status::Paused } else { Status::Active };
            t.status_phase = (!waiting && t.progress_percent == 0).then(|| PREPARING.into());
        });
        if !waiting {
            self.launch(vec![id.to_string()]);
        }
        !waiting
    }

    fn edit(&self, id: &str, edit: impl Fn(&mut Transfer)) {
        self.change_transfers(|list| list.iter_mut().filter(|t| t.id == id).for_each(&edit));
    }

    pub fn pause_all(&self) {
        self.pause_active(false);
    }

    fn pause_active(&self, for_wifi: bool) {
        let active: Vec<String> =
            self.lock().active_transfers.iter().filter(|t| t.status == Status::Active).map(|t| t.id.clone()).collect();
        if active.is_empty() {
            return;
        }
        active.iter().for_each(|id| self.stop_job(id));
        self.change_transfers(|list| {
            for transfer in list.iter_mut().filter(|t| t.status == Status::Active) {
                transfer.status = Status::Paused;
                transfer.waiting_for_wifi |= for_wifi;
                transfer.status_phase = None;
            }
        });
    }

    fn resume_waiting(self: &Arc<Self>) {
        let is_waiting = |t: &Transfer| t.status == Status::Paused && t.waiting_for_wifi;
        if !self.lock().active_transfers.iter().any(is_waiting) {
            return;
        }
        let resumed: Vec<String> = self.change_transfers(|list| {
            let waiting = list.iter_mut().filter(|t| is_waiting(t));
            waiting
                .map(|t| {
                    t.status = Status::Active;
                    t.waiting_for_wifi = false;
                    t.error_message = None;
                    t.status_phase = Some(PREPARING.into());
                    t.id.clone()
                })
                .collect()
        });
        self.launch(resumed);
    }

    pub fn network_changed(self: &Arc<Self>) {
        if !self.lock().settings.wifi_only {
            return;
        }
        if self.host.is_unmetered() {
            self.resume_waiting();
        } else {
            self.pause_active(true);
        }
    }

    pub fn cancel(&self, id: &str) {
        self.stop_job(id);
        let removed = self.change_transfers(|list| {
            let index = list.iter().position(|t| t.id == id)?;
            Some(list.remove(index))
        });
        let _ = fs::remove_dir_all(self.stage_dir(id));
        if let Some(item) = removed {
            if !item.local_file_path.is_empty() {
                let _ = fs::remove_file(&item.local_file_path);
            }
            self.host.remove_thumbnail(id, &item.thumbnail_path);
        }
    }

    pub fn update_settings(self: &Arc<Self>, settings: Settings) {
        let wifi_only = settings.wifi_only;
        let before = self.change(|state| std::mem::replace(&mut state.settings, settings));
        if before.wifi_only && !wifi_only {
            self.resume_waiting();
        } else if !before.wifi_only && wifi_only && !self.host.is_unmetered() {
            self.pause_active(true);
        }
    }

    pub fn rename(&self, id: &str, title: &str) {
        let title = title.trim();
        let Some(item) = self.lock().saved_items.iter().find(|i| i.id == id).cloned() else { return };
        if title.is_empty() {
            return;
        }
        let old = PathBuf::from(&item.local_file_path);
        let ext = old.extension().map(|e| e.to_string_lossy().to_lowercase()).unwrap_or_default();
        let mut path = item.local_file_path.clone();
        if in_vault(&old) && old.exists() {
            let renamed = self.claim_vault_file(title, &ext).and_then(|new| fs::rename(&old, &new).map(|_| new));
            if let Ok(new) = renamed {
                path = new.to_string_lossy().into_owned();
            }
        }
        if let Some(uri) = &item.media_store_uri {
            self.host.rename_in_gallery(uri, &file_name(title, "Grabbit Media", &ext));
        }
        self.change(|state| {
            for item in state.saved_items.iter_mut().filter(|i| i.id == id) {
                item.title = title.to_string();
                item.local_file_path = path.clone();
            }
        });
    }

    pub fn delete(&self, id: &str) {
        let removed = self.change(|state| {
            let index = state.saved_items.iter().position(|i| i.id == id)?;
            Some(state.saved_items.remove(index))
        });
        let Some(item) = removed else { return };
        if in_vault(Path::new(&item.local_file_path)) {
            let _ = fs::remove_file(&item.local_file_path);
        }
        if let Some(uri) = &item.media_store_uri {
            self.host.remove_from_gallery(uri);
        }
        self.host.remove_thumbnail(id, &item.thumbnail_path);
    }

    /// The WhatsApp statuses in the given folders. None when there is no status folder in any of them.
    pub fn statuses(&self, trees: &[&str]) -> Option<Vec<statuses::Status>> {
        statuses::list(&*self.host, trees)
    }

    /// Copies a status into the library. Returns false when that failed, for example because it is gone.
    pub fn save_status(&self, uri: &str, name: &str) -> bool {
        let source = statuses::source(name);
        if self.lock().saved_items.iter().any(|i| i.source_url == source) {
            return true;
        }
        let Some(category) = statuses::category(name) else { return false };
        let ext = links::ext_from_name(name).unwrap_or_default();
        let title = match category {
            Category::Video => "WhatsApp video",
            Category::Music => "WhatsApp audio",
            Category::Image => "WhatsApp photo",
        };
        let id = new_id();
        let stage = self.stage_dir(&id);
        let copy = || -> io::Result<SavedItem> {
            let mut from = self.host.open_document(uri).ok_or(io::ErrorKind::NotFound)?;
            fs::create_dir_all(&stage)?;
            let file = stage.join("status.part");
            if io::copy(&mut from, &mut fs::File::create(&file)?)? == 0 {
                return Err(io::ErrorKind::UnexpectedEof.into());
            }
            self.shelve(&id, &file, &ext, category, title, false, 0, &source, "WhatsApp", String::new())
        };
        let saved = copy();
        let _ = fs::remove_dir_all(&stage);
        let Ok(item) = saved else { return false };
        self.change(|state| state.saved_items.insert(0, item));
        true
    }

    /// Moves a finished file into the vault and the gallery. The caller adds it to the list.
    #[allow(clippy::too_many_arguments)]
    fn shelve(
        &self,
        id: &str,
        file: &Path,
        ext: &str,
        category: Category,
        title: &str,
        is_final_title: bool,
        duration: i32,
        source: &str,
        platform: &str,
        thumbnail_url: String,
    ) -> io::Result<SavedItem> {
        let stage = self.stage_dir(id);
        // Named with its real extension first: the phone's media reader goes by it
        let staged = stage.join(format!("finished.{ext}"));
        fs::rename(file, &staged)?;
        let media = self.host.inspect(&staged);
        let title = media.title.filter(|t| !is_final_title && !t.trim().is_empty()).unwrap_or_else(|| title.to_string());
        let saved = self.claim_vault_file(&title, ext)?;
        if let Err(error) = fs::rename(&staged, &saved) {
            let _ = fs::remove_file(&saved);
            return Err(error);
        }
        let _ = fs::remove_dir_all(&stage);
        let bytes = fs::metadata(&saved).map(|m| m.len() as i64).unwrap_or(0);
        let gallery_name = file_name(&title, "Grabbit Media", ext);
        // The picture may have to come from the network, and a long video takes a while to copy
        let (thumbnail_path, media_store_uri) = std::thread::scope(|scope| {
            let thumbnail = scope.spawn(|| self.host.thumbnail_for_file(id, &saved, &thumbnail_url, source));
            let uri = self.host.add_to_gallery(&saved, &gallery_name, links::mime_for_ext(ext, category), category);
            (thumbnail.join().ok().flatten().unwrap_or_default(), uri)
        });
        Ok(SavedItem {
            id: id.to_string(),
            title,
            category,
            size_label: links::format_bytes(bytes),
            size_bytes: bytes,
            format_label: ext.to_uppercase(),
            date_label: clock::date_label(),
            saved_timestamp_ms: clock::now_ms(),
            source_url: source.to_string(),
            local_file_path: saved.to_string_lossy().into_owned(),
            duration_seconds: if media.duration_seconds > 0 { media.duration_seconds } else { duration },
            is_favorite: false,
            platform: platform.to_string(),
            resolution: media.resolution,
            media_store_uri,
            thumbnail_url,
            thumbnail_path,
        })
    }

    fn stage_dir(&self, id: &str) -> PathBuf {
        self.vault.join(".staging").join(id)
    }

    /// Creates an empty file under a free name, so two downloads can never pick the same one.
    fn claim_vault_file(&self, title: &str, ext: &str) -> io::Result<PathBuf> {
        let base = links::sanitize_file_name(title, "Saved Media");
        let suffix = if ext.is_empty() { String::new() } else { format!(".{ext}") };
        for counter in 1.. {
            let name = if counter == 1 { format!("{base}{suffix}") } else { format!("{base} ({counter}){suffix}") };
            let path = self.vault.join(name);
            match fs::OpenOptions::new().write(true).create_new(true).open(&path) {
                Ok(_) => return Ok(path),
                Err(error) if error.kind() == io::ErrorKind::AlreadyExists => {}
                Err(error) => return Err(error),
            }
        }
        unreachable!("a free name is always found")
    }

    fn stop_job(&self, id: &str) {
        self.queue.lock().unwrap().waiting.retain(|waiting| waiting != id);
        if let Some(job) = self.jobs.lock().unwrap().get(id) {
            job.cancel.set();
        }
    }

    /// Runs these downloads as soon as it is their turn.
    fn launch(self: &Arc<Self>, ids: Vec<String>) {
        {
            let mut queue = self.queue.lock().unwrap();
            queue.waiting.retain(|waiting| !ids.contains(waiting));
            queue.waiting.extend(ids);
        }
        self.start_waiting();
        if self.queue.lock().unwrap().waiting.is_empty() {
            return;
        }
        self.change_transfers(|list| {
            let queue = self.queue.lock().unwrap();
            for transfer in list.iter_mut().filter(|t| t.status == Status::Active) {
                if queue.waiting.contains(&transfer.id) {
                    transfer.status_phase = Some(QUEUED.into());
                }
            }
        });
    }

    fn start_waiting(self: &Arc<Self>) {
        loop {
            let mut queue = self.queue.lock().unwrap();
            if queue.running >= DOWNLOADS_AT_ONCE {
                return;
            }
            let Some(next) = queue.waiting.pop_front() else { return };
            queue.running += 1;
            drop(queue);
            self.run_job(&next);
        }
    }

    fn run_job(self: &Arc<Self>, id: &str) {
        let job = Job { cancel: Cancel::default(), finished: Arc::default() };
        let (cancel, finished) = (job.cancel.clone(), job.finished.clone());
        let previous = self.jobs.lock().unwrap().insert(id.to_string(), job);
        let (engine, id) = (self.clone(), id.to_string());
        std::thread::spawn(move || {
            // The last run may still be closing its files
            if let Some(previous) = previous {
                previous.cancel.set();
                let mut done = previous.finished.0.lock().unwrap();
                while !*done {
                    done = previous.finished.1.wait(done).unwrap();
                }
            }
            let item = engine.lock().active_transfers.iter().find(|t| t.id == id).cloned();
            if let Some(item) = item {
                let stage = engine.stage_dir(&id);
                let run = Run { engine: &engine, item, stage, cancel: cancel.clone() };
                let work = std::panic::AssertUnwindSafe(|| run.start());
                match std::panic::catch_unwind(work) {
                    Ok(Ok(())) | Ok(Err(Stop::Quietly)) => {}
                    Ok(Err(Stop::Failed(message))) => run.fail(&friendly_error(&message)),
                    Err(_) => run.fail(RETRY_MESSAGE),
                }
            }
            // `cancel` cleans up at once, but this run may have had its files open or written one more until now
            if !engine.lock().active_transfers.iter().any(|t| t.id == id) {
                let _ = fs::remove_dir_all(engine.stage_dir(&id));
            }
            let mut jobs = engine.jobs.lock().unwrap();
            if jobs.get(&id).is_some_and(|job| Arc::ptr_eq(&job.finished, &finished)) {
                jobs.remove(&id);
            }
            drop(jobs);
            *finished.0.lock().unwrap() = true;
            finished.1.notify_all();
            engine.queue.lock().unwrap().running -= 1;
            engine.start_waiting();
        });
    }
}

impl Run<'_> {
    fn start(&self) -> Result<(), Stop> {
        let item = &self.item;
        let direct_ext = links::ext_from_url(&item.direct_media_url).unwrap_or_default();
        let has_direct = !item.direct_media_url.is_empty();
        let needs_audio_taken_out = item.category == Category::Music && has_direct && !links::is_audio_ext(&direct_ext);
        let direct = item.direct_as_is
            || (has_direct && !needs_audio_taken_out)
            || (item.extraction_url.is_empty() && !links::needs_extractor(&item.source_url, item.category));
        fs::create_dir_all(&self.stage)?;
        self.edit(true, |t| {
            t.status_phase = Some(STARTING.into());
            t.error_message = None;
            t.speed_bytes_per_sec = 0;
        })?;
        self.fetch_thumbnail(&item.thumbnail_url);
        if direct {
            self.fetch_file()
        } else {
            self.extract()
        }
    }

    /// Changes this download, unless it was paused or cancelled meanwhile.
    fn edit(&self, persist: bool, edit: impl FnOnce(&mut Transfer)) -> Result<(), Stop> {
        let mut state = self.engine.lock();
        let item = state.active_transfers.iter_mut().find(|t| t.id == self.item.id && t.status == Status::Active);
        match item {
            Some(item) if !self.cancel.is_set() => edit(item),
            _ => return Err(Stop::Quietly),
        }
        self.engine.publish(state, false, persist);
        Ok(())
    }

    fn fail(&self, message: &str) {
        let _ = self.edit(true, |t| {
            t.status = Status::Failed;
            t.status_phase = None;
            t.waiting_for_wifi = false;
            t.error_message = Some(message.to_string());
        });
    }

    fn with(&self, change: impl FnOnce(&mut Transfer)) -> Self {
        let mut item = self.item.clone();
        change(&mut item);
        Run { engine: self.engine, item, stage: self.stage.clone(), cancel: self.cancel.clone() }
    }

    fn fetch_thumbnail(&self, url: &str) {
        if url.trim().is_empty() {
            return;
        }
        let (engine, cancel) = (self.engine.clone(), self.cancel.clone());
        let (id, url, source) = (self.item.id.clone(), url.to_string(), self.item.source_url.clone());
        std::thread::spawn(move || {
            let Some(path) = engine.host.cache_thumbnail(&id, &url, &links::fallback_thumbnail(&source)) else { return };
            let mut state = engine.lock();
            if let Some(item) = state.active_transfers.iter_mut().find(|t| t.id == id) {
                if !cancel.is_set() && item.thumbnail_path != path {
                    item.thumbnail_path = path;
                    engine.publish(state, false, false);
                }
            } else if !state.saved_items.iter().any(|i| i.id == id) {
                drop(state);
                engine.host.remove_thumbnail(&id, &path);
            }
        });
    }

    // Files that can be fetched as they are

    fn fetch_file(&self) -> Result<(), Stop> {
        let item = &self.item;
        let url = if item.direct_media_url.is_empty() { &item.source_url } else { &item.direct_media_url };
        let part = self.stage.join("download.part");
        let own_title = Some(item.title.as_str()).filter(|t| *t != "Saved Video Clip" && !t.ends_with(" Media")).unwrap_or("");
        let title_for = |disposition: Option<&str>| links::friendly_title(url, own_title, disposition);
        let category_for = |mime: &str| {
            if item.quality_label.trim().is_empty() { links::infer_category(url, mime) } else { item.category }
        };
        let on_progress = |p: Progress| {
            let title = title_for(p.file.disposition.as_deref());
            let category = category_for(&p.file.content_type);
            let persist = self.engine.persist_due();
            let _ = self.edit(persist, |t| {
                t.title = title;
                t.category = category;
                t.progress_percent = percent(p.done, p.file.total);
                t.downloaded_bytes = p.done as i64;
                t.total_bytes = p.file.total as i64;
                t.speed_bytes_per_sec = p.speed as i64;
                t.status_phase = None;
            });
        };
        let request = download::Request { url, referer: &item.referer_url, headers: &[], target: &part };
        let file = match download::download(&request, &self.cancel, &on_progress)? {
            Outcome::Cancelled => return Err(Stop::Quietly),
            Outcome::NotAFile => {
                clear(&self.stage);
                if item.category == Category::Image {
                    self.fail("Image unavailable at this link");
                    return Ok(());
                }
                return self
                    .with(|t| {
                        t.direct_media_url.clear();
                        t.direct_as_is = false;
                    })
                    .extract();
            }
            Outcome::Done(file) => file,
        };
        let category = category_for(&file.content_type);
        let from_mime = links::ext_from_mime(&file.content_type).map(str::to_string);
        let from_name = file.disposition.as_deref().and_then(links::disposition_filename).and_then(|n| links::ext_from_name(&n));
        let from_url = links::ext_from_url(url).filter(|e| category != Category::Image || links::is_image_ext(e));
        let ext = from_mime
            .clone()
            .filter(|_| category == Category::Image)
            .or(from_name)
            .or(from_url)
            .or(from_mime)
            .unwrap_or_else(|| match category {
                Category::Music => "mp3".into(),
                Category::Image => "jpg".into(),
                Category::Video => "mp4".into(),
            });
        self.finish(&part, &ext, category, &title_for(file.disposition.as_deref()), 0)
    }

    // Links that need the extractor

    fn extract(&self) -> Result<(), Stop> {
        let error = match self.extract_with_extractor() {
            Err(Stop::Failed(message)) => message,
            other => return other,
        };
        if !self.item.extraction_url.is_empty() || self.cancel.is_set() {
            return Err(Stop::Failed(error));
        }
        // The page's own markup may still name the file
        let source = &self.item.source_url;
        let page = if links::is_short_or_share(source) { scraper::resolve_redirect(source) } else { source.clone() };
        let Some(page) = scraper::scrape(&page).filter(|p| p.has_media()) else { return Err(Stop::Failed(error)) };
        let title = page.title.clone().unwrap_or_else(|| self.item.title.clone());
        let thumbnail = page.thumbnail_url.clone().unwrap_or_else(|| self.item.thumbnail_url.clone());
        self.edit(true, |t| {
            t.title = title.clone();
            t.thumbnail_url = thumbnail.clone();
            t.status_phase = Some(STARTING.into());
            t.error_message = None;
        })?;
        if thumbnail != self.item.thumbnail_url {
            self.fetch_thumbnail(&thumbnail);
        }
        clear(&self.stage);
        let is_audio = links::is_audio_ext(&links::ext_from_url(&page.media_url).unwrap_or_default());
        let needs_extractor = page.is_manifest || (self.item.category == Category::Music && !is_audio);
        let next = self.with(|t| {
            t.title = title;
            t.thumbnail_url = thumbnail;
            t.referer_url = page.page_url;
            t.info_json_path.clear();
            if needs_extractor {
                t.extraction_url = page.media_url;
            } else {
                t.direct_media_url = page.media_url;
            }
        });
        if needs_extractor {
            next.extract_with_extractor()
        } else {
            next.fetch_file()
        }
    }

    fn extract_with_extractor(&self) -> Result<(), Stop> {
        let item = &self.item;
        let target = if item.extraction_url.is_empty() { &item.source_url } else { &item.extraction_url };
        let mut title = item.title.clone();
        let mut duration = 0;
        let mut info_file = None;
        let mut chosen = self.with(|_| ());
        if item.extraction_url.is_empty() {
            let known = PathBuf::from(&item.info_json_path);
            let known_info = is_fresh(&known).then(|| fs::read_to_string(&known).ok()).flatten().and_then(|raw| Info::parse(&raw));
            let (path, root) = match known_info {
                Some(root) => (known, root),
                None => {
                    let path = self.engine.analyzer.info_file(target);
                    let root = self.engine.analyzer.describe(target, &path, &self.cancel)?;
                    (part_file(&path, item.part), root.into_part(item.part))
                }
            };
            chosen = self.with_best_format(&root);
            let found = root.primary();
            duration = found.duration as i32;
            if item.quality_label.trim().is_empty() && !found.title.trim().is_empty() {
                title = found.title.trim().to_string();
                self.edit(true, |t| t.title = title.clone())?;
            }
            // The extractor is told about the streams that are already here, and only joins or converts them
            chosen.fetch_streams(&root)?;
            info_file = Some(path);
        }
        if item.category == Category::Music {
            drop_half_converted(&self.stage, item.audio_format.ext());
        }
        let result = chosen.run_extractor(target, info_file.as_deref());
        let result = match result {
            Err(Failure::Failed(_)) if info_file.is_some() => {
                // Addresses in the stored description may have expired: ask again, once
                clear(&self.stage);
                chosen.run_extractor(target, None)
            }
            other => other,
        };
        result?;
        let file = finished_file(&self.stage, None).ok_or_else(|| Stop::Failed(NOT_FOUND.into()))?;
        let ext = file.extension().map(|e| e.to_string_lossy().to_lowercase()).unwrap_or_else(|| match item.category {
            Category::Music => item.audio_format.ext().into(),
            _ => "mp4".into(),
        });
        self.finish(&file, &ext, item.category, &title, duration)
    }

    /// A video from a list was picked before anything was known about its streams. Now the best one can be named.
    fn with_best_format(&self, root: &Info) -> Self {
        let item = &self.item;
        if item.category != Category::Video || item.format_id.is_some() || item.max_short_side.is_none() {
            return self.with(|_| ());
        }
        let options = info::to_analysis(&item.source_url, &item.source_url, root, "").video_options;
        let best = options.iter().find(|o| o.max_short_side <= item.max_short_side).or(options.last()).cloned();
        let Some(best) = best else { return self.with(|_| ()) };
        let _ = self.edit(false, |t| t.quality_label = best.short_badge.clone());
        self.with(|t| {
            t.format_id = best.format_id;
            t.has_audio_track = best.has_audio_track;
        })
    }

    /// Fetches the chosen streams over several connections. Anything unusual is left to the extractor.
    fn fetch_streams(&self, root: &Info) -> Result<(), Stop> {
        let item = &self.item;
        let format_id = item.format_id.as_deref();
        let streams = info::plain_streams(root, item.category, item.audio_format, format_id, item.has_audio_track);
        let Some(streams) = streams else { return Ok(()) };
        let done: Vec<Mutex<(u64, u64, u64)>> = streams.iter().map(|_| Mutex::default()).collect();
        let moved = AtomicBool::new(false);
        let shown = Mutex::new(Instant::now() - SHOW_EVERY);
        let report = |index: usize, p: Progress| {
            let before = std::mem::replace(&mut *done[index].lock().unwrap(), (p.done, p.file.total, p.speed));
            if before.1 > 0 && p.done > before.0 {
                moved.store(true, Ordering::Relaxed);
            }
            let sums: Vec<(u64, u64, u64)> = done.iter().map(|d| *d.lock().unwrap()).collect();
            let sum = |pick: fn(&(u64, u64, u64)) -> u64| sums.iter().map(pick).sum::<u64>();
            // The total means nothing until every stream has reported its size
            let total = if sums.iter().all(|s| s.1 > 0) { sum(|s| s.1) } else { 0 };
            let mut shown = shown.lock().unwrap();
            if shown.elapsed() < SHOW_EVERY {
                return;
            }
            *shown = Instant::now();
            let persist = self.engine.persist_due();
            let _ = self.edit(persist, |t| {
                t.progress_percent = percent(sum(|s| s.0), total).min(95).max(t.progress_percent);
                t.downloaded_bytes = sum(|s| s.0) as i64;
                t.total_bytes = total as i64;
                t.speed_bytes_per_sec = sum(|s| s.2) as i64;
                t.status_phase = None;
            });
        };
        let fetch = |index: usize| -> io::Result<Outcome> {
            let stream = streams[index];
            // The names under which the extractor looks for finished parts
            let name = match streams.len() {
                1 => format!("media.{}", stream.ext),
                _ => format!("media.f{}.{}", stream.format_id, stream.ext),
            };
            let target = self.stage.join(&name);
            if target.exists() {
                let size = fs::metadata(&target)?.len();
                *done[index].lock().unwrap() = (size, size, 0);
                return Ok(Outcome::NotAFile); // finished before a pause
            }
            let part = self.stage.join(format!("{name}.grab"));
            let headers: Vec<(String, String)> = stream
                .http_headers
                .iter()
                .flatten()
                .filter(|(name, _)| !name.eq_ignore_ascii_case("Accept-Encoding"))
                .map(|(name, value)| (name.clone(), value.clone()))
                .collect();
            let request = download::Request { url: &stream.url, referer: &item.referer_url, headers: &headers, target: &part };
            let outcome = download::download(&request, &self.cancel, &|p| report(index, p))?;
            if matches!(outcome, Outcome::Done(_)) {
                fs::rename(&part, &target)?;
            }
            Ok(outcome)
        };
        let outcomes: Vec<io::Result<Outcome>> = std::thread::scope(|scope| {
            let others: Vec<_> = (1..streams.len()).map(|index| scope.spawn(move || fetch(index))).collect();
            let mut outcomes = vec![fetch(0)];
            outcomes.extend(others.into_iter().map(|t| t.join().unwrap_or_else(|_| Err(io::Error::other("stopped")))));
            outcomes
        });
        if self.cancel.is_set() {
            return Err(Stop::Quietly);
        }
        for outcome in outcomes {
            match outcome {
                // The connection dropped: what is here stays, and resuming goes on from there
                Err(error) if http::is_network(&error) && (moved.load(Ordering::Relaxed) || !self.engine.host.is_online()) => {
                    return Err(error.into());
                }
                Err(error) if error.kind() == io::ErrorKind::StorageFull => return Err(error.into()),
                _ => {}
            }
        }
        for entry in fs::read_dir(&self.stage)?.flatten() {
            let name = entry.file_name().to_string_lossy().into_owned();
            if name.contains(".grab") {
                let _ = fs::remove_file(entry.path());
            }
        }
        Ok(())
    }

    fn run_extractor(&self, target: &str, info_file: Option<&Path>) -> Result<(), Failure> {
        let args = self.extractor_args(target, info_file);
        let shown = Mutex::new(Instant::now() - SHOW_EVERY);
        let on_line = |line: &str| {
            let finishing = extractor::is_finishing(line);
            let (percent, speed) = extractor::parse_progress(line);
            let mut shown = shown.lock().unwrap();
            if !finishing && shown.elapsed() < SHOW_EVERY {
                return;
            }
            *shown = Instant::now();
            let persist = finishing || self.engine.persist_due();
            let _ = self.edit(persist, |t| {
                if finishing {
                    t.progress_percent = t.progress_percent.max(96);
                    t.speed_bytes_per_sec = 0;
                    t.status_phase = Some(FINISHING.into());
                } else {
                    t.progress_percent = t.progress_percent.max(percent.unwrap_or(0).min(99));
                    t.speed_bytes_per_sec = speed.unwrap_or(t.speed_bytes_per_sec);
                    if t.progress_percent > 0 {
                        t.status_phase = None;
                    }
                }
            });
        };
        self.engine.extractor.run(&args, &self.cancel, Some(&on_line)).map(drop)
    }

    fn extractor_args(&self, target: &str, info_file: Option<&Path>) -> Vec<String> {
        let item = &self.item;
        let mut args: Vec<String> = [
            "--no-playlist",
            "--continue",
            "--no-mtime",
            "--newline",
            "--no-check-certificates",
            "--geo-bypass",
            "--concurrent-fragments",
            "8",
            "--http-chunk-size",
            "10M",
            "--buffer-size",
            "64K",
            "--retries",
            "3",
            "--fragment-retries",
            "3",
            "--socket-timeout",
            "20",
            "--embed-metadata",
        ]
        .map(String::from)
        .to_vec();
        let mut add = |name: &str, value: String| args.extend([name.to_string(), value]);
        add("--cache-dir", self.engine.extractor.cache_dir().to_string_lossy().into_owned());
        add("-o", format!("{}/media.%(ext)s", self.stage.to_string_lossy()));
        if !item.referer_url.is_empty() {
            add("--referer", item.referer_url.clone());
            add("--user-agent", links::USER_AGENT.into());
        }
        if item.category == Category::Music {
            add("-f", links::audio_selector(item.audio_format).into());
            add("--audio-format", item.audio_format.ext().into());
            match item.audio_format {
                AudioFormat::M4aOriginal => {}
                AudioFormat::Mp3High => add("--audio-quality", "320K".into()),
                AudioFormat::Mp3Compact => add("--audio-quality", "128K".into()),
            }
            args.push("-x".into());
        } else {
            add("-f", links::video_selector(item.max_short_side, item.format_id.as_deref(), item.has_audio_track));
            add("--merge-output-format", "mp4".into());
        }
        if info_file.is_none() && item.part > 0 {
            args.extend(["--playlist-items".into(), item.part.to_string()]);
        }
        match info_file {
            Some(path) => args.extend(["--load-info-json".into(), path.to_string_lossy().into_owned()]),
            None => args.push(target.to_string()),
        }
        args
    }

    /// Moves a finished file into the library and tells the phone about it.
    fn finish(&self, file: &Path, ext: &str, category: Category, title: &str, duration: i32) -> Result<(), Stop> {
        self.edit(false, |t| {
            t.progress_percent = t.progress_percent.max(99);
            t.speed_bytes_per_sec = 0;
        })?;
        let engine = self.engine;
        let thumbnail_url = engine
            .lock()
            .active_transfers
            .iter()
            .find(|t| t.id == self.item.id)
            .map_or(self.item.thumbnail_url.clone(), |t| t.thumbnail_url.clone());
        let source = &self.item.source_url;
        let platform = links::platform(source);
        // The files of a post all carry the same title inside; ours tells them apart
        let is_final_title = self.item.part > 0;
        let item =
            engine.shelve(&self.item.id, file, ext, category, title, is_final_title, duration, source, platform, thumbnail_url)?;
        let title = item.title.clone();
        let mut state = engine.lock();
        let Some(index) = state.active_transfers.iter().position(|t| t.id == item.id) else {
            drop(state);
            // Cancelled at the last moment
            let _ = fs::remove_file(&item.local_file_path);
            engine.host.remove_thumbnail(&item.id, &item.thumbnail_path);
            if let Some(uri) = &item.media_store_uri {
                engine.host.remove_from_gallery(uri);
            }
            return Err(Stop::Quietly);
        };
        state.active_transfers.remove(index);
        state.saved_items.retain(|i| i.id != item.id);
        state.saved_items.insert(0, item);
        let notify = state.settings.notify_when_saved;
        engine.publish(state, true, true);
        if notify {
            engine.host.announce_saved(&self.item.id, &title, category);
        }
        Ok(())
    }
}

/// The second value tells whether anything differs from what is stored.
fn load_state(file: &Path) -> (AppState, bool) {
    let mut state: AppState = fs::read(file).ok().and_then(|raw| serde_json::from_slice(&raw).ok()).unwrap_or_default();
    let before = (state.saved_items.len(), state.active_transfers.len());
    state.saved_items.retain(|i| !i.id.starts_with("seed-") && !i.local_file_path.is_empty() && Path::new(&i.local_file_path).exists());
    state.active_transfers.retain(|t| !t.id.starts_with("seed-"));
    let mut changed = before != (state.saved_items.len(), state.active_transfers.len());
    // Downloads that were running when the app was closed can be resumed
    for transfer in state.active_transfers.iter_mut().filter(|t| t.status == Status::Active) {
        transfer.status = Status::Paused;
        transfer.status_phase = None;
        changed = true;
    }
    (state, changed)
}

fn percent(done: u64, total: u64) -> i32 {
    // Without a size from the server there is no real percentage
    (done * 100).checked_div(total).map_or(0, |p| p.min(99) as i32)
}

fn is_fresh(file: &Path) -> bool {
    let Ok(meta) = fs::metadata(file) else { return false };
    let age = meta.modified().ok().and_then(|at| SystemTime::now().duration_since(at).ok());
    meta.is_file() && meta.len() > 0 && age.is_none_or(|age| age < INFO_IS_FRESH)
}

fn in_vault(file: &Path) -> bool {
    file.parent().and_then(|dir| dir.file_name()).is_some_and(|name| name == "vault")
}

fn file_name(title: &str, fallback: &str, ext: &str) -> String {
    let base = links::sanitize_file_name(title, fallback);
    if ext.is_empty() { base } else { format!("{base}.{ext}") }
}

fn clear(stage: &Path) {
    for entry in fs::read_dir(stage).into_iter().flatten().flatten() {
        let _ = fs::remove_file(entry.path());
    }
}

/// The largest file that is not a leftover or a cover image.
/// A song paused while being converted leaves half a file under its final name. The extractor would take that
/// for the finished song, so it goes when the file it was made from is still there.
pub fn drop_half_converted(stage: &Path, ext: &str) {
    let half = stage.join(format!("media.{ext}"));
    if half.exists() && finished_file(stage, Some(&half)).is_some() {
        let _ = fs::remove_file(half);
    }
}

fn finished_file(stage: &Path, except: Option<&Path>) -> Option<PathBuf> {
    let leftovers = ["part", "ytdl", "temp", "tmp", "json", "info", "meta", "grab"];
    fs::read_dir(stage)
        .ok()?
        .flatten()
        .filter_map(|entry| {
            let ext = entry.path().extension().map(|e| e.to_string_lossy().to_lowercase()).unwrap_or_default();
            let meta = entry.metadata().ok()?;
            let usable = Some(entry.path().as_path()) != except && meta.is_file() && meta.len() > 0 && !leftovers.contains(&ext.as_str()) && !links::is_image_ext(&ext);
            usable.then(|| (meta.len(), entry.path()))
        })
        .max()
        .map(|(_, path)| path)
}

pub fn friendly_error(raw: &str) -> String {
    let message = raw.to_lowercase();
    let has = |words: &[&str]| words.iter().any(|word| message.contains(word));
    if has(&["not a bot", "too many requests", "error 429"]) {
        "The site is busy — try again later"
    } else if has(&["private", "login", "sign in", "cookies"]) {
        "Private or login-required link"
    } else if has(&["unavailable", "not available", "removed", "404"]) {
        "Video unavailable or removed"
    } else if has(&["unsupported url", "no suitable"]) {
        "Unsupported link — try another URL"
    } else if has(&["network", "timed out", "resolve host", "connection", "body closed"]) {
        "Network error — tap Resume"
    } else if has(&["no space", "storage"]) {
        "Not enough storage space"
    } else {
        RETRY_MESSAGE
    }
    .to_string()
}

fn new_id() -> String {
    use ring::rand::{SecureRandom, SystemRandom};
    let mut bytes = [0u8; 16];
    SystemRandom::new().fill(&mut bytes).expect("the system can make random numbers");
    bytes[6] = bytes[6] & 0x0f | 0x40;
    bytes[8] = bytes[8] & 0x3f | 0x80;
    let hex: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
    format!("{}-{}-{}-{}-{}", &hex[..8], &hex[8..12], &hex[12..16], &hex[16..20], &hex[20..])
}
