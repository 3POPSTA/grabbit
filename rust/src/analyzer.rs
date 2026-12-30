//! Finds out what a link really offers. Every choice shown was reported by the site or its server.

use crate::cancel::Cancel;
use crate::engine::Host;
use crate::extractor::{sha256, Extractor, Failure};
use crate::info::{self, Info};
use crate::models::{Analysis, AudioFormat, Category, QualityOption};
use crate::scraper::{self, ImageCandidate, Scraped};
use crate::{http, links, posts};
use serde::Deserialize;
use serde_json::value::RawValue;
use std::collections::{HashMap, HashSet, VecDeque};
use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant, SystemTime};

const CACHE_FOR: Duration = Duration::from_secs(10 * 60);
const CACHE_ENTRIES: usize = 24;
const INFO_FILE_MAX_AGE: Duration = Duration::from_secs(30 * 60);
/// Nearly every image tells its size in here. Only one with a long preamble is asked for more.
const IMAGE_START_BYTES: u64 = 16 << 10;
const IMAGE_HEADER_BYTES: u64 = 128 << 10;
const MAX_IMAGE_PROBES: usize = 35;
const PROBES_AT_ONCE: usize = 6;
/// Each one is a Python program that takes about 60 MB, so several links take turns.
const LOOKUPS_AT_ONCE: usize = 2;
/// A list longer than this is cut off here.
const MAX_PARTS: usize = 100;
/// Needs no JavaScript solving, which can take minutes on a phone.
const QUICK_YOUTUBE_CLIENT: &str = "visionos";
pub const NO_MEDIA: &str = "No downloadable video, audio, or image found at this link.";
const LOOKUP_FAILED: &str = "Could not read this post. Check your connection and try again.";
const PRIVATE: &str = "This post is private, or the site only shows it after signing in.";
const TURNED_AWAY: &str = "The site is turning this connection away for now. Try again later.";

#[derive(Default)]
struct Lookup {
    answer: Mutex<Option<Analysis>>,
    answered: Condvar,
    cancel: Cancel,
}

#[derive(Default)]
struct Memory {
    recent: VecDeque<(String, Instant, Analysis)>,
    running: HashMap<String, Arc<Lookup>>,
}

pub struct Analyzer {
    extractor: Arc<Extractor>,
    info_dir: PathBuf,
    memory: Mutex<Memory>,
    lookups: (Mutex<usize>, Condvar),
}

#[derive(Clone)]
struct ImageProbe {
    url: String,
    content_type: String,
    bytes: i64,
    width: i32,
    height: i32,
}

/// Shown while the link is looked up. Has nothing to choose from yet.
pub fn instant(raw_url: &str) -> Analysis {
    let url = links::normalize(raw_url);
    Analysis {
        resolved_url: url.clone(),
        title: links::friendly_title(&url, "", None),
        platform: links::platform(&url).to_string(),
        thumbnail_url: links::quick_thumbnail(&url),
        is_inspecting: true,
        url,
        ..Analysis::default()
    }
}

impl Analyzer {
    pub fn new(extractor: Arc<Extractor>, info_dir: PathBuf) -> Self {
        Analyzer { extractor, info_dir, memory: Mutex::default(), lookups: Default::default() }
    }

    pub fn is_busy(&self) -> bool {
        !self.memory.lock().unwrap().running.is_empty()
    }

    /// Stops every lookup except those of the given links, so nothing runs on for a link that was closed.
    pub fn keep_only(&self, raw_urls: &[&str]) {
        let kept: Vec<String> = raw_urls.iter().map(|url| links::normalize(url)).collect();
        self.memory.lock().unwrap().running.retain(|url, lookup| {
            let keep = kept.contains(url);
            if !keep {
                lookup.cancel.set();
            }
            keep
        });
    }

    /// Links asked for twice at the same time are looked up once, and good answers are remembered for a while.
    pub fn analyze(&self, raw_url: &str, host: &dyn Host) -> Analysis {
        let url = links::normalize(raw_url);
        let mut memory = self.memory.lock().unwrap();
        memory.recent.retain(|(_, at, _)| at.elapsed() < CACHE_FOR);
        if let Some(index) = memory.recent.iter().position(|(known, _, _)| *known == url) {
            let entry = memory.recent.remove(index).expect("index is valid");
            let answer = entry.2.clone();
            memory.recent.push_back(entry);
            return answer;
        }
        if let Some(pending) = memory.running.get(&url).cloned() {
            drop(memory);
            let mut answer = pending.answer.lock().unwrap();
            while answer.is_none() {
                answer = pending.answered.wait(answer).unwrap();
            }
            return answer.clone().expect("answer is set");
        }
        let pending = Arc::new(Lookup::default());
        memory.running.insert(url.clone(), pending.clone());
        drop(memory);

        let run = std::panic::AssertUnwindSafe(|| self.look_up(&url, host, &pending.cancel));
        let answer = std::panic::catch_unwind(run).unwrap_or_else(|_| nothing_found(&url, &url));
        let mut memory = self.memory.lock().unwrap();
        // A stopped lookup may have been replaced by a new one for the same link
        if memory.running.get(&url).is_some_and(|current| Arc::ptr_eq(current, &pending)) {
            memory.running.remove(&url);
        }
        // A failed lookup is not remembered, so it can be tried again
        if answer.error_message.is_none() {
            memory.recent.push_back((url, Instant::now(), answer.clone()));
            if memory.recent.len() > CACHE_ENTRIES {
                memory.recent.pop_front();
            }
        }
        drop(memory);
        *pending.answer.lock().unwrap() = Some(answer.clone());
        pending.answered.notify_all();
        answer
    }

    fn look_up(&self, url: &str, host: &dyn Host, cancel: &Cancel) -> Analysis {
        // 1. Short and share links
        let resolved = if links::is_short_or_share(url) { scraper::resolve_redirect(url) } else { url.to_string() };
        let platform = match links::platform(&resolved) {
            "Web" => links::platform(url),
            known => known,
        };

        // 2. The file itself, and 4. the extractor. Both run at once unless the address already says which it is.
        if links::is_direct_media(&resolved) {
            if let Some(found) = probe_file(url, &resolved, platform) {
                return found;
            }
        }
        let base = Analysis {
            resolved_url: resolved.clone(),
            platform: platform.to_string(),
            is_inspecting: false,
            ..instant(url)
        };

        // 3. Photo posts on sites that list them openly
        if cancel.is_set() {
            return nothing_found(url, &resolved);
        }
        if let Some(found) = posts::read(&resolved).and_then(|post| from_post(&base, post)) {
            return found;
        }
        let info_file = self.info_file(&resolved);
        let is_known_post = links::is_known_post(&resolved);
        // On X the extractor leaves the photos of a post out
        let is_x_post = scraper::x_post(&resolved).is_some();
        let mut rendered = None;
        let extracted = if platform == "YouTube" || links::is_direct_media(&resolved) {
            self.describe(&resolved, &info_file, cancel)
        } else if is_known_post {
            // These pages are never a file themselves. Sites turn a request away now and then, so ask twice.
            match self.describe(&resolved, &info_file, cancel) {
                Err(Failure::Failed(reason)) if why_failed(&reason) == LOOKUP_FAILED => {
                    cancel.sleep(Duration::from_secs(1));
                    self.describe(&resolved, &info_file, cancel)
                }
                answer => answer,
            }
        } else {
            let (file, extracted) = std::thread::scope(|scope| {
                let extractor = scope.spawn(|| self.describe(&resolved, &info_file, cancel));
                if is_x_post {
                    rendered = Some(rendered_images(&resolved, host));
                    return (None, extractor.join().unwrap_or(Err(Failure::Cancelled)));
                }
                let file = probe_file(url, &resolved, platform);
                if file.is_some() {
                    cancel.set();
                }
                (file, extractor.join().unwrap_or(Err(Failure::Cancelled)))
            });
            if let Some(file) = file {
                return file;
            }
            extracted
        };
        if cancel.is_set() {
            return nothing_found(url, &resolved);
        }
        let failure = match &extracted {
            Err(Failure::Failed(reason)) => why_failed(reason),
            _ => NO_MEDIA,
        };
        if let Ok(root) = extracted {
            let found = self.from_extractor(&base, root, &info_file);
            if found.has_options() {
                let photos = rendered.map(|(_, photos)| photos).unwrap_or_default();
                return if photos.is_empty() { with_cover_image(found, &resolved) } else { with_photos(found, photos) };
            }
        }

        // 5. The page's own markup
        if let Some(page) = scraper::scrape(&resolved) {
            let is_cover_only = !page.has_media();
            let found = from_page(&base, page);
            if found.has_options() && !(is_known_post && is_cover_only) {
                return found;
            }
        }
        if is_known_post {
            // The picture left on the page is only a cover, and must not pass for the post
            return Analysis { error_message: Some(failure.into()), ..nothing_found(url, &resolved) };
        }

        // 6. Pages that only show their images after JavaScript runs
        let is_post = scraper::page_to_render(&resolved) != resolved;
        let (title, photos) = rendered.unwrap_or_else(|| rendered_images(&resolved, host));
        if photos.is_empty() {
            return nothing_found(url, &resolved);
        }
        let base = Analysis { title: title.unwrap_or(base.title.clone()), scraped_referer: resolved, ..base };
        photo_analysis(base, photos, is_post)
    }

    /// Turns the extractor's description into choices: one set, or one per file of a post.
    pub fn from_extractor(&self, base: &Analysis, root: Info, info_file: &Path) -> Analysis {
        let parts = root.parts();
        if parts.is_empty() {
            return match info::photo(&root) {
                Some(photo) => {
                    let title = root.title.replacen("Video by ", "Photo by ", 1);
                    let photos = verify_images(vec![photo_candidates(photo.0, &photo.1)], &base.resolved_url);
                    photo_analysis(Analysis { title, scraped_referer: links::origin_referer(&base.resolved_url), ..base.clone() }, photos, true)
                }
                None => info::to_analysis(&base.url, &base.resolved_url, &root, &info_file.to_string_lossy()),
            };
        }
        let photos: Vec<(usize, (String, String))> =
            parts.iter().filter_map(|(part, entry)| Some((*part, info::photo(entry)?))).collect();
        let groups = photos.iter().map(|(_, photo)| photo_candidates(photo.0.clone(), &photo.1)).collect();
        let mut verified = probe_images(groups, &base.resolved_url);
        let mut items: Vec<Analysis> = Vec::new();
        for (part, entry) in &parts {
            if entry.is_link() {
                if !entry.is_gone() {
                    items.push(info::link_analysis(entry));
                }
            } else if let Some(at) = photos.iter().position(|(photo, _)| photo == part) {
                let Some(found) = verified.iter().position(|(index, _)| *index == at) else { continue };
                let (_, probe) = verified.remove(found);
                items.push(Analysis {
                    thumbnail_url: photos[at].1 .1.clone(),
                    scraped_referer: links::origin_referer(&base.resolved_url),
                    image_options: vec![probe.into_option("image_direct".into())],
                    ..base.clone()
                });
            } else {
                let file = part_file(info_file, *part);
                items.push(Analysis { part: *part, ..info::part_analysis(base, entry, &file.to_string_lossy()) });
            }
        }
        let title = Some(root.title.trim()).filter(|t| !t.is_empty()).unwrap_or(&base.title).to_string();
        let named = parts.iter().all(|(_, entry)| entry.is_link());
        collect(Analysis { title, ..base.clone() }, items, true, named)
    }

    /// One description per link, kept on disk so the download can start without looking the link up again.
    pub fn info_file(&self, resolved_url: &str) -> PathBuf {
        self.info_dir.join(format!("{}.info.json", &sha256(resolved_url.as_bytes())[..24]))
    }

    /// Asks the extractor what is at a link and stores its answer in `info_file`.
    pub fn describe(&self, url: &str, info_file: &Path, cancel: &Cancel) -> Result<Info, Failure> {
        fs::create_dir_all(&self.info_dir)?;
        self.remove_old_info();
        if links::platform(url) == "YouTube" {
            match self.describe_as(url, info_file, cancel, Some(QUICK_YOUTUBE_CLIENT)) {
                Ok(root) if !info::to_analysis(url, url, &root, "").video_options.is_empty() => return Ok(root),
                Err(Failure::Cancelled) => return Err(Failure::Cancelled),
                _ => {} // the usual way in can still work
            }
        }
        self.describe_as(url, info_file, cancel, None)
    }

    fn describe_as(&self, url: &str, info_file: &Path, cancel: &Cancel, client: Option<&str>) -> Result<Info, Failure> {
        let mut args: Vec<String> = [
            "--dump-single-json",
            "--no-playlist",
            "--no-warnings",
            "--no-check-certificates",
            "--geo-bypass",
            "--socket-timeout",
            "15",
            "--cache-dir",
        ]
        .map(String::from)
        .to_vec();
        args.push(self.extractor.cache_dir().to_string_lossy().into_owned());
        if let Some(client) = client {
            args.extend(["--extractor-args".into(), format!("youtube:player_client={client}")]);
        }
        // A list names its videos at once; each is looked up only when it is downloaded
        args.extend(["--flat-playlist".into(), "--playlist-items".into(), format!("1:{MAX_PARTS}")]);
        if links::platform(url) == "Instagram" {
            // Photos have no streams, and are described all the same
            args.push("--ignore-no-formats-error".into());
        }
        args.push(url.to_string());
        let turn = self.wait_for_turn(cancel)?;
        let output = self.extractor.run(&args, cancel, None)?;
        drop(turn);
        let raw = output.trim();
        let root = Info::parse(raw).ok_or_else(|| Failure::Failed("Unsupported URL".into()))?;
        let parts = root.parts();
        if let [(_, only)] = parts[..] {
            if only.is_link() && only.url != url {
                return self.describe_as(&only.url.clone(), info_file, cancel, client);
            }
        }
        if !parts.is_empty() {
            #[derive(Deserialize)]
            struct Parts<'a> {
                #[serde(borrow)]
                entries: Vec<&'a RawValue>,
            }
            // Each part is stored on its own, so its download does not carry the others along
            let list: Parts = serde_json::from_str(raw).map_err(io::Error::from)?;
            for (index, entry) in list.entries.iter().enumerate() {
                fs::write(part_file(info_file, index + 1), entry.get())?;
            }
        }
        fs::write(info_file, raw)?;
        Ok(root)
    }

    fn wait_for_turn(&self, cancel: &Cancel) -> Result<Turn<'_>, Failure> {
        let mut running = self.lookups.0.lock().unwrap_or_else(|e| e.into_inner());
        while *running >= LOOKUPS_AT_ONCE {
            if cancel.is_set() {
                return Err(Failure::Cancelled);
            }
            let wait = self.lookups.1.wait_timeout(running, Duration::from_millis(250));
            running = wait.unwrap_or_else(|e| e.into_inner()).0;
        }
        *running += 1;
        Ok(Turn(self))
    }

    fn remove_old_info(&self) {
        for entry in fs::read_dir(&self.info_dir).into_iter().flatten().flatten() {
            let age = entry.metadata().and_then(|m| m.modified()).ok().and_then(|at| SystemTime::now().duration_since(at).ok());
            if age.is_some_and(|age| age > INFO_FILE_MAX_AGE) {
                let _ = fs::remove_file(entry.path());
            }
        }
    }
}

/// A place among the lookups that may run at the same time. Given back when dropped.
struct Turn<'a>(&'a Analyzer);

impl Drop for Turn<'_> {
    fn drop(&mut self) {
        *self.0.lookups.0.lock().unwrap_or_else(|e| e.into_inner()) -= 1;
        self.0.lookups.1.notify_one();
    }
}

/// Where the description of one part of a post is kept.
pub fn part_file(info_file: &Path, part: usize) -> PathBuf {
    if part == 0 { info_file.to_path_buf() } else { info_file.with_extension(format!("{part}.json")) }
}

/// Offers the files of a post together. One that turns out to hold a single file is shown as just that file.
fn collect(base: Analysis, mut items: Vec<Analysis>, is_post: bool, named: bool) -> Analysis {
    items.retain(Analysis::has_options);
    if items.len() == 1 {
        let only = items.remove(0);
        return Analysis { title: if named { only.title.clone() } else { base.title }, url: base.url, ..only };
    }
    if !named {
        for (index, item) in items.iter_mut().enumerate() {
            item.title = format!("{} ({})", base.title, index + 1);
        }
    }
    let thumbnail_url = items.iter().map(|i| &i.thumbnail_url).find(|t| !t.is_empty()).cloned().unwrap_or_default();
    Analysis { thumbnail_url, items, is_post, ..base }
}

fn photo_analysis(base: Analysis, photos: Vec<QualityOption>, is_post: bool) -> Analysis {
    let items = photo_items(&base, photos);
    collect(base, items, is_post, false)
}

fn photo_items(base: &Analysis, photos: Vec<QualityOption>) -> Vec<Analysis> {
    let item = |photo: QualityOption| Analysis {
        thumbnail_url: photo.direct_download_url.clone(),
        image_options: vec![photo],
        ..base.clone()
    };
    photos.into_iter().map(item).collect()
}

/// Adds a post's photos to the videos the extractor found in it.
fn with_photos(found: Analysis, photos: Vec<QualityOption>) -> Analysis {
    let base = Analysis {
        items: Vec::new(),
        video_options: Vec::new(),
        audio_options: Vec::new(),
        info_json_path: String::new(),
        duration_seconds: 0,
        part: 0,
        ..found.clone()
    };
    let mut items = if found.items.is_empty() { vec![Analysis { image_options: Vec::new(), ..found }] } else { found.items };
    items.extend(photo_items(&base, photos));
    collect(Analysis { image_options: Vec::new(), ..base }, items, true, false)
}

fn from_post(base: &Analysis, post: posts::Post) -> Option<Analysis> {
    let referer = links::origin_referer(&base.resolved_url);
    // Sizes the site did not tell are read from the files themselves
    let unknown: Vec<usize> = (0..post.media.len())
        .filter(|i| post.media[*i].category == Category::Image && post.media[*i].width <= 0)
        .take(MAX_IMAGE_PROBES)
        .collect();
    let groups = unknown.iter().map(|i| vec![ImageCandidate { url: post.media[*i].url.clone(), width: 0, height: 0 }]).collect();
    let probes = probe_images(groups, &referer);
    let items = post.media.into_iter().enumerate().map(|(index, media)| {
        let ext = links::ext_from_url(&media.url).filter(|e| links::is_image_ext(e) || links::is_video_ext(e) || links::is_audio_ext(e));
        let mut item = Analysis { thumbnail_url: media.thumbnail_url, scraped_referer: referer.clone(), ..base.clone() };
        let named = |id: &str, label: &str, badge: &str| {
            let mut option = QualityOption::new(id, label, media.category).sized(media.bytes);
            option.short_badge = ext.as_ref().map_or(badge.to_string(), |e| e.to_uppercase());
            option.direct_download_url = media.url.clone();
            option.audio_format = AudioFormat::M4aOriginal;
            option
        };
        match media.category {
            Category::Image => {
                let known = unknown.iter().position(|i| *i == index);
                let probe = known.and_then(|at| probes.iter().find(|(i, _)| *i == at));
                item.image_options = vec![match probe {
                    Some((_, probe)) => probe.clone().into_option("image_direct".into()),
                    None => info::image_option("image_direct".into(), &media.url, ext.as_deref(), media.width, media.height, media.bytes),
                }];
            }
            Category::Video => item.video_options = vec![named("video_direct", "Original video", "Video")],
            Category::Music => item.audio_options = vec![named("audio_direct", "Sound", "Sound")],
        }
        item
    });
    let title: String = post.title.split_whitespace().collect::<Vec<_>>().join(" ").chars().take(120).collect();
    let title = if title.is_empty() { base.title.clone() } else { title };
    let found = collect(Analysis { title, ..base.clone() }, items.collect(), true, false);
    found.has_options().then_some(found)
}

/// The photos a page shows once its JavaScript ran, in their order on the page, with its title.
fn rendered_images(url: &str, host: &dyn Host) -> (Option<String>, Vec<QualityOption>) {
    let address = scraper::page_to_render(url);
    let Some(page) = host.render_page(&address).and_then(|raw| scraper::parse_rendered(&raw)) else { return (None, Vec::new()) };
    let is_x = scraper::x_post(url).is_some();
    let groups = page
        .images
        .into_iter()
        // The still image of a video is not one of the photos
        .filter(|image| !is_x || image.url.contains("pbs.twimg.com/media/"))
        .map(|image| match scraper::full_size_variant(&image.url) {
            Some(url) => vec![ImageCandidate { url, width: 0, height: 0 }, image],
            None => vec![image],
        })
        .collect();
    let mut probes = probe_images(groups, url);
    if address == url {
        // An ordinary page: what it is about is most likely its largest picture
        probes.sort_by_key(|(_, p)| std::cmp::Reverse(p.width as i64 * p.height as i64));
    }
    (page.title.filter(|_| address == url), into_options(probes))
}

fn photo_candidates(full: String, small: &str) -> Vec<ImageCandidate> {
    let mut found = vec![ImageCandidate { url: full, width: 0, height: 0 }];
    if !small.is_empty() && small != found[0].url {
        found.push(ImageCandidate { url: small.to_string(), width: 0, height: 0 });
    }
    found
}

/// What to tell the user when a post could not be read.
pub fn why_failed(reason: &str) -> &'static str {
    let reason = reason.to_lowercase();
    let has = |words: &[&str]| words.iter().any(|word| reason.contains(word));
    if has(&["not a bot", "too many requests", "error 429"]) {
        TURNED_AWAY
    } else if has(&["private", "login", "log in", "sign in", "cookies"]) {
        PRIVATE
    } else if has(&["no video", "no media", "unavailable", "not available", "removed", "404"]) {
        NO_MEDIA
    } else {
        LOOKUP_FAILED
    }
}

fn nothing_found(url: &str, resolved: &str) -> Analysis {
    Analysis {
        resolved_url: resolved.to_string(),
        platform: match links::platform(resolved) {
            "Web" => links::platform(url),
            known => known,
        }
        .to_string(),
        is_inspecting: false,
        error_message: Some(NO_MEDIA.into()),
        ..instant(url)
    }
}

fn from_page(base: &Analysis, page: Scraped) -> Analysis {
    // Two questions to the network that do not depend on each other
    let (images, stream) = std::thread::scope(|scope| {
        let stream = page.has_media().then(|| scope.spawn(|| page_stream(&page)));
        let images = verify_images(page.images.iter().map(|image| vec![image.clone()]).collect(), &page.page_url);
        (images, stream.map(|asked| asked.join().unwrap_or_else(|panic| std::panic::resume_unwind(panic))))
    });
    if !page.has_media() && images.len() > 1 {
        let title = page.title.clone().unwrap_or_else(|| base.title.clone());
        return photo_analysis(Analysis { title, scraped_referer: page.page_url.clone(), ..base.clone() }, images, false);
    }
    let (mut videos, mut audios) = (Vec::new(), Vec::new());
    match page.category {
        Category::Music => audios.extend(stream),
        Category::Video => videos.extend(stream),
        Category::Image => {}
    }
    let first_image = images.first().map(|o| o.direct_download_url.clone());
    Analysis {
        title: page.title.unwrap_or_else(|| links::friendly_title(&base.resolved_url, "", None)),
        thumbnail_url: page.thumbnail_url.or(first_image).unwrap_or(base.thumbnail_url.clone()),
        scraped_media_url: page.media_url,
        scraped_is_manifest: page.is_manifest,
        scraped_referer: page.page_url,
        video_options: videos,
        audio_options: audios,
        image_options: images,
        ..base.clone()
    }
}

fn page_stream(page: &Scraped) -> QualityOption {
    let ext = links::ext_from_url(&page.media_url)
        .filter(|e| (2..=4).contains(&e.len()) && e != "m3u8" && e != "mpd")
        .map(|e| e.to_uppercase());
    let bytes = if page.is_manifest { 0 } else { remote_size(&page.media_url, &page.page_url) };
    let (id, label, badge) = match page.category {
        Category::Music => ("audio_source", "Original audio", "Audio"),
        _ => ("video_source", "Original video", "Video"),
    };
    let mut option = QualityOption::new(id, label, page.category).sized(bytes);
    option.short_badge = ext.clone().unwrap_or_else(|| badge.into());
    option.subtitle = ext.unwrap_or_default();
    option.audio_format = AudioFormat::M4aOriginal;
    option
}

fn remote_size(url: &str, referer: &str) -> i64 {
    http::get(url, referer, Some((0, Some(0)))).ok().filter(|r| r.is_success()).map_or(0, |response| {
        let size = response.full_size();
        response.finish();
        size
    })
}

/// A link that is a video, audio or image file itself.
fn probe_file(original_url: &str, resolved_url: &str, platform: &str) -> Option<Analysis> {
    let referer = links::origin_referer(resolved_url);
    let response = http::get(resolved_url, &referer, Some((0, Some(0)))).ok().filter(|r| r.is_success())?;
    let mime = response.content_type();
    if ["text/html", "mpegurl", "dash+xml", "application/json"].iter().any(|kind| mime.contains(kind)) {
        return None;
    }
    let disposition = response.header("Content-Disposition").map(str::to_string);
    let bytes = response.full_size();
    let url = response.url.clone();
    response.finish();

    let named_ext = disposition.as_deref().and_then(links::disposition_filename).and_then(|name| links::ext_from_name(&name));
    let ext = named_ext.or_else(|| links::ext_from_url(&url)).or_else(|| links::ext_from_mime(&mime).map(str::to_string));
    let known = ext.as_deref().unwrap_or("");
    let unnamed_type = mime.contains("octet-stream") || mime.trim().is_empty();
    let has_name = disposition.as_deref().is_some_and(|d| !d.trim().is_empty());
    let category = if mime.starts_with("image/") || (unnamed_type && links::is_image_ext(known)) {
        Category::Image
    } else if mime.starts_with("audio/") || (unnamed_type && links::is_audio_ext(known)) {
        Category::Music
    } else if mime.starts_with("video/") || (unnamed_type && ext.is_some() && (links::is_direct_media(&url) || has_name)) {
        Category::Video
    } else {
        return None;
    };

    let mut found = Analysis {
        url: original_url.to_string(),
        resolved_url: resolved_url.to_string(),
        title: links::friendly_title(resolved_url, "", disposition.as_deref()),
        platform: platform.to_string(),
        thumbnail_url: if category == Category::Image { url.clone() } else { links::quick_thumbnail(original_url) },
        is_direct_file: true,
        direct_file_url: url.clone(),
        scraped_referer: referer.clone(),
        ..Analysis::default()
    };
    if category == Category::Image {
        let probe = probe_image(&url, &referer);
        let (width, height) = probe.as_ref().map_or((0, 0), |p| (p.width, p.height));
        let size = if bytes > 0 { bytes } else { probe.as_ref().map_or(0, |p| p.bytes) };
        let address = probe.map_or(url, |p| p.url);
        found.image_options = vec![info::image_option("image_direct".into(), &address, ext.as_deref(), width, height, size)];
        return Some(found);
    }
    let (id, label, badge) = match category {
        Category::Music => ("audio_direct", "Original audio", "Audio"),
        _ => ("video_direct", "Original video", "Video"),
    };
    let ext = ext.map(|e| e.to_uppercase());
    let mut option = QualityOption::new(id, label, category).sized(bytes);
    option.short_badge = ext.clone().unwrap_or_else(|| badge.into());
    option.subtitle = ext.unwrap_or_default();
    option.direct_download_url = url;
    if category == Category::Music {
        option.audio_format = AudioFormat::M4aOriginal;
        found.audio_options = vec![option];
    } else {
        found.video_options = vec![option];
    }
    Some(found)
}

/// Offers the cover image too, once it is known to exist.
fn with_cover_image(mut found: Analysis, page: &str) -> Analysis {
    if !found.items.is_empty() || !found.image_options.is_empty() || found.thumbnail_url.trim().is_empty() {
        return found;
    }
    let cover = ImageCandidate { url: found.thumbnail_url.clone(), width: 0, height: 0 };
    found.image_options = verify_images(vec![vec![cover]], page);
    for option in &mut found.image_options {
        let size = if option.label == "Image" { "" } else { &option.label };
        let parts: Vec<&str> = [size, &option.subtitle].into_iter().filter(|part| !part.is_empty()).collect();
        option.subtitle = parts.join(" • ");
        option.label = "Cover image".into();
    }
    found
}

/// The images that exist and are worth offering, largest first.
fn verify_images(candidates: Vec<Vec<ImageCandidate>>, referer: &str) -> Vec<QualityOption> {
    let mut probes = probe_images(candidates, referer);
    probes.sort_by_key(|(_, p)| std::cmp::Reverse(p.width as i64 * p.height as i64));
    into_options(probes)
}

fn into_options(probes: Vec<(usize, ImageProbe)>) -> Vec<QualityOption> {
    probes.into_iter().enumerate().map(|(index, (_, probe))| probe.into_option(format!("image_{index}"))).collect()
}

/// Checks images that may each have several addresses, and keeps the first address that works.
/// Leaves out icons and pictures that came up before. Each comes with its place in `candidates`.
fn probe_images(mut candidates: Vec<Vec<ImageCandidate>>, referer: &str) -> Vec<(usize, ImageProbe)> {
    candidates.truncate(MAX_IMAGE_PROBES);
    let next = std::sync::atomic::AtomicUsize::new(0);
    let probes: Mutex<Vec<(usize, ImageProbe)>> = Mutex::default();
    std::thread::scope(|scope| {
        for _ in 0..candidates.len().min(PROBES_AT_ONCE) {
            scope.spawn(|| {
                while let Some((index, addresses)) = {
                    let index = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                    candidates.get(index).map(|c| (index, c))
                } {
                    let found = addresses.iter().find_map(|candidate| {
                        let mut probe = probe_image(&candidate.url, referer)?;
                        if probe.width <= 0 || probe.height <= 0 {
                            (probe.width, probe.height) = (candidate.width, candidate.height);
                        }
                        Some(probe)
                    });
                    probes.lock().unwrap().extend(found.map(|probe| (index, probe)));
                }
            });
        }
    });
    let mut probes = probes.into_inner().unwrap();
    probes.sort_by_key(|(index, _)| *index);
    let mut seen = HashSet::new();
    probes.retain(|(_, p)| {
        let tiny = (1..150).contains(&p.width) && (1..150).contains(&p.height);
        !tiny && (p.bytes <= 0 || p.width <= 0 || seen.insert((p.width, p.height, p.bytes)))
    });
    probes
}

impl ImageProbe {
    fn into_option(self, id: String) -> QualityOption {
        let ext = links::ext_from_mime(&self.content_type).map(str::to_string).or_else(|| links::ext_from_url(&self.url));
        info::image_option(id, &self.url, ext.as_deref(), self.width, self.height, self.bytes)
    }
}

/// Reads just the start of an image: enough to know that it is one, and its real size.
fn probe_image(url: &str, referer: &str) -> Option<ImageProbe> {
    let probe = probe_image_start(url, referer, IMAGE_START_BYTES)?;
    if probe.width > 0 || (1..=IMAGE_START_BYTES as i64).contains(&probe.bytes) {
        return Some(probe);
    }
    probe_image_start(url, referer, IMAGE_HEADER_BYTES).or(Some(probe))
}

fn probe_image_start(url: &str, referer: &str, wanted: u64) -> Option<ImageProbe> {
    let fetch = || -> io::Result<Option<ImageProbe>> {
        let response = http::get(url, referer, Some((0, Some(wanted - 1))))?;
        let content_type = response.content_type();
        let final_url = response.url.clone();
        let unnamed_type = content_type.contains("octet-stream") || content_type.trim().is_empty();
        let is_image = content_type.starts_with("image/")
            || (unnamed_type && links::ext_from_url(&final_url).is_some_and(|ext| links::is_image_ext(&ext)));
        if !response.is_success() || !is_image || content_type.contains("svg") {
            return Ok(None);
        }
        let bytes = response.full_size();
        let start = response.read_up_to(wanted as usize)?;
        let size = imagesize::blob_size(&start).ok();
        Ok(Some(ImageProbe {
            url: final_url,
            content_type,
            bytes,
            width: size.map_or(0, |s| s.width as i32),
            height: size.map_or(0, |s| s.height as i32),
        }))
    };
    fetch().ok().flatten()
}
