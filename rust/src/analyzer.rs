//! Finds out what a link really offers. Every choice shown was reported by the site or its server.

use crate::cancel::Cancel;
use crate::engine::Host;
use crate::extractor::{sha256, Extractor, Failure};
use crate::info::{self, Info};
use crate::models::{Analysis, AudioFormat, Category, QualityOption};
use crate::scraper::{self, ImageCandidate, Scraped};
use crate::{http, links};
use std::collections::{HashMap, HashSet, VecDeque};
use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant, SystemTime};

const CACHE_FOR: Duration = Duration::from_secs(10 * 60);
const CACHE_ENTRIES: usize = 24;
const INFO_FILE_MAX_AGE: Duration = Duration::from_secs(30 * 60);
const IMAGE_HEADER_BYTES: u64 = 128 << 10;
const MAX_IMAGE_PROBES: usize = 20;
const PROBES_AT_ONCE: usize = 6;
/// Needs no JavaScript solving, which can take minutes on a phone.
const QUICK_YOUTUBE_CLIENT: &str = "visionos";
pub const NO_MEDIA: &str = "No downloadable video, audio, or image found at this link.";

type Pending = Arc<(Mutex<Option<Analysis>>, Condvar)>;

#[derive(Default)]
struct Memory {
    recent: VecDeque<(String, Instant, Analysis)>,
    running: HashMap<String, Pending>,
}

pub struct Analyzer {
    extractor: Arc<Extractor>,
    info_dir: PathBuf,
    memory: Mutex<Memory>,
}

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
        Analyzer { extractor, info_dir, memory: Mutex::default() }
    }

    pub fn is_busy(&self) -> bool {
        !self.memory.lock().unwrap().running.is_empty()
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
            let mut answer = pending.0.lock().unwrap();
            while answer.is_none() {
                answer = pending.1.wait(answer).unwrap();
            }
            return answer.clone().expect("answer is set");
        }
        let pending = Pending::default();
        memory.running.insert(url.clone(), pending.clone());
        drop(memory);

        let run = std::panic::AssertUnwindSafe(|| self.look_up(&url, host));
        let answer = std::panic::catch_unwind(run).unwrap_or_else(|_| nothing_found(&url, &url));
        let mut memory = self.memory.lock().unwrap();
        memory.running.remove(&url);
        // A failed lookup is not remembered, so it can be tried again
        if answer.error_message.is_none() {
            memory.recent.push_back((url, Instant::now(), answer.clone()));
            if memory.recent.len() > CACHE_ENTRIES {
                memory.recent.pop_front();
            }
        }
        drop(memory);
        *pending.0.lock().unwrap() = Some(answer.clone());
        pending.1.notify_all();
        answer
    }

    fn look_up(&self, url: &str, host: &dyn Host) -> Analysis {
        // 1. Short and share links
        let resolved = if links::is_short_or_share(url) { scraper::resolve_redirect(url) } else { url.to_string() };
        let platform = match links::platform(&resolved) {
            "Web" => links::platform(url),
            known => known,
        };

        // 2. The file itself, and 3. the extractor. Both run at once unless the address already says which it is.
        if links::is_direct_media(&resolved) {
            if let Some(found) = probe_file(url, &resolved, platform) {
                return found;
            }
        }
        let info_file = self.info_file(&resolved);
        let extracted = if platform == "YouTube" || links::is_direct_media(&resolved) {
            self.describe(&resolved, &info_file, &Cancel::default())
        } else {
            let cancel = Cancel::default();
            let (file, extracted) = std::thread::scope(|scope| {
                let extractor = scope.spawn(|| self.describe(&resolved, &info_file, &cancel));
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
        if let Ok(root) = extracted {
            let found = info::to_analysis(url, &resolved, &root, &info_file.to_string_lossy());
            drop(root);
            if found.has_options() {
                return with_cover_image(found, &resolved);
            }
        }

        // 4. The page's own markup
        let base = Analysis {
            resolved_url: resolved.clone(),
            platform: platform.to_string(),
            is_inspecting: false,
            ..instant(url)
        };
        if let Some(page) = scraper::scrape(&resolved) {
            let found = from_page(&base, page);
            if found.has_options() {
                return found;
            }
        }

        // 5. Pages that only show their images after JavaScript runs
        let address = scraper::page_to_render(&resolved);
        let rendered = host.render_page(&address).and_then(|raw| scraper::parse_rendered(&raw));
        if let Some(rendered) = rendered {
            let mut candidates = Vec::new();
            for image in rendered.images {
                if let Some(url) = scraper::full_size_variant(&image.url) {
                    candidates.push(ImageCandidate { url, width: 0, height: 0 });
                }
                candidates.push(image);
            }
            let images = verify_images(candidates, &resolved);
            if let Some(first) = images.first() {
                return Analysis {
                    title: rendered.title.filter(|_| address == resolved).unwrap_or(base.title.clone()),
                    thumbnail_url: first.direct_download_url.clone(),
                    scraped_referer: resolved.clone(),
                    image_options: images,
                    ..base
                };
            }
        }
        nothing_found(url, &resolved)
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
        args.push(url.to_string());
        let output = self.extractor.run(&args, cancel, None)?;
        let raw = output.trim();
        let root = Info::parse(raw).ok_or_else(|| Failure::Failed("Unsupported URL".into()))?;
        fs::write(info_file, raw)?;
        Ok(root)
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
    let images = verify_images(page.images.clone(), &page.page_url);
    let stream = page.has_media().then(|| page_stream(&page));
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
    if !found.image_options.is_empty() || found.thumbnail_url.trim().is_empty() {
        return found;
    }
    let cover = ImageCandidate { url: found.thumbnail_url.clone(), width: 0, height: 0 };
    found.image_options = verify_images(vec![cover], page);
    for option in &mut found.image_options {
        let size = if option.label == "Image" { "" } else { &option.label };
        let parts: Vec<&str> = [size, &option.subtitle].into_iter().filter(|part| !part.is_empty()).collect();
        option.subtitle = parts.join(" • ");
        option.label = "Cover image".into();
    }
    found
}

/// Keeps the images that exist, are not icons and are not the same picture twice. Largest first.
fn verify_images(mut candidates: Vec<ImageCandidate>, referer: &str) -> Vec<QualityOption> {
    candidates.truncate(MAX_IMAGE_PROBES);
    let next = std::sync::atomic::AtomicUsize::new(0);
    let probes: Mutex<Vec<(usize, ImageProbe)>> = Mutex::default();
    std::thread::scope(|scope| {
        for _ in 0..candidates.len().min(PROBES_AT_ONCE) {
            scope.spawn(|| {
                while let Some((index, candidate)) = {
                    let index = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                    candidates.get(index).map(|c| (index, c))
                } {
                    if let Some(mut probe) = probe_image(&candidate.url, referer) {
                        if probe.width <= 0 || probe.height <= 0 {
                            (probe.width, probe.height) = (candidate.width, candidate.height);
                        }
                        probes.lock().unwrap().push((index, probe));
                    }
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
    probes.sort_by_key(|(_, p)| std::cmp::Reverse(p.width as i64 * p.height as i64));
    probes
        .into_iter()
        .enumerate()
        .map(|(index, (_, p))| {
            let ext = links::ext_from_mime(&p.content_type).map(str::to_string).or_else(|| links::ext_from_url(&p.url));
            info::image_option(format!("image_{index}"), &p.url, ext.as_deref(), p.width, p.height, p.bytes)
        })
        .collect()
}

/// Reads just the start of an image: enough to know that it is one, and its real size.
fn probe_image(url: &str, referer: &str) -> Option<ImageProbe> {
    let fetch = || -> io::Result<Option<ImageProbe>> {
        let response = http::get(url, referer, Some((0, Some(IMAGE_HEADER_BYTES - 1))))?;
        let content_type = response.content_type();
        let final_url = response.url.clone();
        let unnamed_type = content_type.contains("octet-stream") || content_type.trim().is_empty();
        let is_image = content_type.starts_with("image/")
            || (unnamed_type && links::ext_from_url(&final_url).is_some_and(|ext| links::is_image_ext(&ext)));
        if !response.is_success() || !is_image || content_type.contains("svg") {
            return Ok(None);
        }
        let bytes = response.full_size();
        let start = response.read_up_to(IMAGE_HEADER_BYTES as usize)?;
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
