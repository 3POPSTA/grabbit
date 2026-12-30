//! Reads the extractor's description of a link and turns it into the choices the app shows.

use crate::links::{self, is_http};
use crate::models::{Analysis, AudioFormat, Category, QualityOption};
use crate::regex;
use serde::{Deserialize, Deserializer};
use serde_json::Value;
use std::collections::{BTreeMap, HashMap};

/// A video, a playlist entry or a single stream: the extractor uses the same field names for all of them.
/// Only what is needed is kept, so large descriptions stay cheap to read.
#[derive(Deserialize, Default, Debug, Clone)]
#[serde(default)]
pub struct Info {
    #[serde(deserialize_with = "text")]
    pub title: String,
    #[serde(deserialize_with = "number")]
    pub duration: f64,
    #[serde(deserialize_with = "text")]
    pub extractor_key: String,
    #[serde(deserialize_with = "text")]
    pub thumbnail: String,
    pub thumbnails: Option<Vec<Thumb>>,
    pub formats: Option<Vec<Info>>,
    pub entries: Option<Vec<Option<Info>>>,
    #[serde(rename = "_type", deserialize_with = "text")]
    pub kind: String,
    #[serde(deserialize_with = "text")]
    pub format_id: String,
    #[serde(deserialize_with = "text")]
    pub url: String,
    #[serde(deserialize_with = "text")]
    pub ext: String,
    #[serde(deserialize_with = "text")]
    pub vcodec: String,
    #[serde(deserialize_with = "text")]
    pub acodec: String,
    #[serde(deserialize_with = "text")]
    pub protocol: String,
    #[serde(deserialize_with = "text")]
    pub cookies: String,
    #[serde(deserialize_with = "number")]
    pub width: f64,
    #[serde(deserialize_with = "number")]
    pub height: f64,
    #[serde(deserialize_with = "number")]
    pub tbr: f64,
    #[serde(deserialize_with = "number")]
    pub filesize: f64,
    #[serde(deserialize_with = "number")]
    pub filesize_approx: f64,
    pub http_headers: Option<HashMap<String, String>>,
}

#[derive(Deserialize, Default, Debug, Clone)]
#[serde(default)]
pub struct Thumb {
    #[serde(deserialize_with = "text")]
    url: String,
    #[serde(deserialize_with = "number")]
    width: f64,
    #[serde(deserialize_with = "number")]
    height: f64,
    #[serde(deserialize_with = "number")]
    preference: f64,
}

fn text<'de, D: Deserializer<'de>>(source: D) -> Result<String, D::Error> {
    Ok(match Value::deserialize(source)? {
        Value::String(text) => text,
        Value::Number(number) => number.to_string(),
        _ => String::new(),
    })
}

fn number<'de, D: Deserializer<'de>>(source: D) -> Result<f64, D::Error> {
    Ok(match Value::deserialize(source)? {
        Value::Number(number) => number.as_f64().unwrap_or(0.0),
        Value::String(text) => text.trim().parse().unwrap_or(0.0),
        _ => 0.0,
    })
}

impl Info {
    pub fn parse(raw: &str) -> Option<Info> {
        serde_json::from_str(raw).ok()
    }

    /// The videos and photos of a post or list, with their place in it counted from 1.
    pub fn parts(&self) -> Vec<(usize, &Info)> {
        let entries = self.entries.as_deref().unwrap_or(&[]);
        entries.iter().enumerate().filter_map(|(index, entry)| Some((index + 1, entry.as_ref()?))).collect()
    }

    /// Takes one part out of a post. The item itself when it has no such part.
    pub fn into_part(mut self, part: usize) -> Info {
        let entry = part.checked_sub(1).and_then(|index| self.entries.as_mut()?.get_mut(index)?.take());
        entry.unwrap_or(self)
    }

    /// Only an address so far: a list names its videos without looking each of them up.
    pub fn is_link(&self) -> bool {
        self.kind.starts_with("url") && is_http(&self.url)
    }

    /// Lists on YouTube keep a place for videos that were removed or made private.
    pub fn is_gone(&self) -> bool {
        let title = self.title.trim();
        links::platform(&self.url) == "YouTube"
            && self.duration <= 0.0
            && (title.is_empty() || matches!(title, "[Private video]" | "[Deleted video]"))
    }

    /// A playlist's first entry, or the item itself.
    pub fn primary(&self) -> &Info {
        if self.formats.as_ref().is_some_and(|f| !f.is_empty()) {
            return self;
        }
        self.entries.iter().flatten().flatten().next().unwrap_or(self)
    }

    /// Some extractors return a single top-level stream instead of a list.
    fn streams(&self) -> &[Info] {
        match &self.formats {
            Some(formats) if !formats.is_empty() => formats,
            _ if !self.url.is_empty() && !self.is_link() => std::slice::from_ref(self),
            _ => &[],
        }
    }

    fn bytes(&self) -> i64 {
        [self.filesize, self.filesize_approx].into_iter().find(|b| *b > 0.0).unwrap_or(0.0) as i64
    }

    fn has_audio(&self) -> bool {
        !self.acodec.trim().is_empty() && self.acodec != "none"
    }

    fn is_audio_only(&self) -> bool {
        self.vcodec == "none" && self.has_audio()
    }

    fn best_thumbnail(&self) -> String {
        let list = self.thumbnails.as_deref().unwrap_or(&[]);
        let area = |t: &Thumb| (t.width * t.height) as i64;
        let best = list
            .iter()
            .filter(|t| is_http(t.url.trim()) && area(t) > 0)
            // The first of equals wins
            .rev()
            .max_by(|a, b| area(a).cmp(&area(b)).then(a.preference.total_cmp(&b.preference)));
        if let Some(best) = best {
            return best.url.trim().to_string();
        }
        if is_http(self.thumbnail.trim()) {
            return self.thumbnail.trim().to_string();
        }
        list.iter().rev().map(|t| t.url.trim()).find(|u| is_http(u)).unwrap_or("").to_string()
    }

    /// Large enough for a tile, and much smaller than the photo itself where the site offers that.
    fn small_thumbnail(&self) -> String {
        let width = |t: &Thumb| {
            // Instagram only writes the size inside the address
            let named = || regex!(r"[_/]s(\d{3,4})x\d{3,4}").captures(&t.url).and_then(|c| c[1].parse().ok()).unwrap_or(0.0);
            if t.width > 0.0 { t.width } else { named() }
        };
        let list = self.thumbnails.as_deref().unwrap_or(&[]);
        let fitting = list.iter().filter(|t| is_http(t.url.trim()) && width(t) >= 320.0);
        fitting.min_by(|a, b| width(a).total_cmp(&width(b))).map(|t| t.url.trim().to_string()).unwrap_or_else(|| self.best_thumbnail())
    }

    /// Lower for formats that would need converting to play everywhere.
    fn score(&self) -> i32 {
        let codec = self.vcodec.to_ascii_lowercase();
        let mut score = 0;
        if codec.starts_with("avc") || codec.starts_with("h264") {
            score += 4;
        }
        if self.ext.eq_ignore_ascii_case("mp4") {
            score += 2;
        }
        if self.has_audio() {
            score += 1;
        }
        score
    }

    fn better_than(&self, other: &Info) -> bool {
        self.score().cmp(&other.score()).then(self.tbr.total_cmp(&other.tbr)).is_gt()
    }
}

fn tier(short_side: i32) -> Option<i32> {
    Some(match short_side {
        1800.. => 2160,
        1200.. => 1440,
        900.. => 1080,
        600.. => 720,
        420.. => 480,
        300.. => 384,
        200.. => 240,
        1.. => 144,
        _ => return None,
    })
}

pub fn to_analysis(original_url: &str, resolved_url: &str, root: &Info, info_path: &str) -> Analysis {
    let target = root.primary();
    let title = [&target.title, &root.title]
        .into_iter()
        .map(|t| t.trim())
        .find(|t| !t.is_empty())
        .map(str::to_string)
        .unwrap_or_else(|| links::friendly_title(resolved_url, "", None));
    let thumbnail_url = [target.best_thumbnail(), root.best_thumbnail(), links::quick_thumbnail(original_url)]
        .into_iter()
        .find(|t| !t.is_empty())
        .unwrap_or_default();
    let platform = match links::platform(resolved_url) {
        // The two names yt-dlp has for an ordinary web page
        "Web" if !["", "Generic", "HTML5MediaEmbed"].contains(&target.extractor_key.trim()) => target.extractor_key.clone(),
        known => known.to_string(),
    };
    let duration = if target.duration > 0.0 { target.duration } else { root.duration };

    let (mut audio_bytes, mut m4a_bytes) = (0i64, 0i64);
    let (mut saw_audio, mut saw_unknown_audio) = (false, false);
    let mut videos: Vec<&Info> = Vec::new();
    let mut image_options = Vec::new();
    for stream in target.streams() {
        let (width, height) = (stream.width as i32, stream.height as i32);
        if links::is_image_ext(&stream.ext) {
            if is_http(&stream.url) {
                let id = if stream.format_id.is_empty() { "0" } else { &stream.format_id };
                let ext = Some(stream.ext.as_str());
                image_options.push(image_option(format!("image_fmt_{id}"), &stream.url, ext, width, height, stream.bytes()));
            }
            continue;
        }
        saw_unknown_audio |= stream.acodec.trim().is_empty();
        saw_audio |= stream.has_audio();
        let is_video = stream.vcodec != "none" && (width > 0 || height > 0 || !stream.vcodec.trim().is_empty());
        if !is_video {
            if stream.has_audio() {
                // Downloads take the M4A stream when there is one, so its size is the one to report
                if stream.ext.eq_ignore_ascii_case("m4a") || stream.acodec.starts_with("mp4a") {
                    m4a_bytes = m4a_bytes.max(stream.bytes());
                }
                audio_bytes = audio_bytes.max(stream.bytes());
            }
            continue;
        }
        if !stream.ext.eq_ignore_ascii_case("mhtml") {
            videos.push(stream);
        }
    }
    if m4a_bytes > 0 {
        audio_bytes = m4a_bytes;
    }

    // One choice per resolution that is really there
    let mut tiers: BTreeMap<i32, (&Info, i32)> = BTreeMap::new();
    for video in &videos {
        let (width, height) = (video.width as i32, video.height as i32);
        let short_side = if width > 0 && height > 0 { width.min(height) } else { width.max(height) };
        let Some(tier) = tier(short_side) else { continue };
        if tiers.get(&tier).is_none_or(|(known, _)| video.better_than(known)) {
            tiers.insert(tier, (video, short_side));
        }
    }
    let mut video_options: Vec<QualityOption> = tiers
        .iter()
        .rev()
        .map(|(tier, (video, short_side))| {
            let bytes = match video.bytes() {
                0 => 0,
                own if video.has_audio() => own,
                own if audio_bytes > 0 => own + audio_bytes,
                _ => 0,
            };
            let mut option = QualityOption::new(format!("video_{tier}"), format!("{short_side}p"), Category::Video).sized(bytes);
            if video.width > 0.0 && video.height > 0.0 {
                option.subtitle = format!("{}×{}", video.width as i32, video.height as i32);
            }
            option.max_short_side = Some(*tier);
            option.format_id = Some(video.format_id.clone());
            option.has_audio_track = video.has_audio();
            option
        })
        .collect();
    if video_options.is_empty() {
        let best = videos.iter().copied().reduce(|best, next| if next.better_than(best) { next } else { best });
        if let Some(best) = best {
            let bytes = if best.has_audio() { best.bytes() } else { 0 };
            let mut option = QualityOption::new("video_source", "Original video", Category::Video).sized(bytes);
            option.short_badge = "Video".into();
            option.subtitle = best.ext.to_uppercase();
            option.format_id = Some(best.format_id.clone());
            option.has_audio_track = best.has_audio();
            video_options.push(option);
        }
    }

    let has_audio = saw_audio || (saw_unknown_audio && !videos.is_empty());
    Analysis {
        url: original_url.to_string(),
        resolved_url: resolved_url.to_string(),
        title,
        platform,
        thumbnail_url,
        duration_seconds: duration.max(0.0) as i32,
        info_json_path: info_path.to_string(),
        video_options,
        audio_options: if has_audio { audio_options(audio_bytes) } else { Vec::new() },
        image_options,
        ..Analysis::default()
    }
}

/// The photo of a post the extractor describes without any stream. Instagram gives its photos this way.
pub fn photo(entry: &Info) -> Option<(String, String)> {
    let full = entry.best_thumbnail();
    (entry.extractor_key == "Instagram" && entry.streams().is_empty() && !full.is_empty()).then(|| (full, entry.small_thumbnail()))
}

/// A video of a post, with the choices the site offers for it.
pub fn part_analysis(base: &Analysis, entry: &Info, info_path: &str) -> Analysis {
    Analysis { thumbnail_url: entry.small_thumbnail(), ..to_analysis(&base.url, &base.resolved_url, entry, info_path) }
}

/// An entry of a list that is looked up when its download starts.
pub fn link_analysis(entry: &Info) -> Analysis {
    let url = entry.url.trim().to_string();
    let is_audio = links::infer_category(&url, "") == Category::Music;
    let title = Some(entry.title.trim()).filter(|t| !t.is_empty()).map(str::to_string);
    // Which sizes there are is not known yet; the best one within the limit is taken
    let video = |limit: i32| {
        let mut option = QualityOption::new(format!("video_{limit}"), format!("Up to {limit}p"), Category::Video);
        option.short_badge = format!("Up to {limit}p");
        option.max_short_side = Some(limit);
        option
    };
    Analysis {
        resolved_url: url.clone(),
        title: title.unwrap_or_else(|| links::friendly_title(&url, "", None)),
        platform: links::platform(&url).to_string(),
        thumbnail_url: Some(entry.small_thumbnail()).filter(|t| !t.is_empty()).unwrap_or_else(|| links::quick_thumbnail(&url)),
        duration_seconds: entry.duration.max(0.0) as i32,
        video_options: if is_audio { Vec::new() } else { vec![video(1080), video(480)] },
        audio_options: audio_options(0),
        url,
        ..Analysis::default()
    }
}

/// Only the original stream has a size that is known in advance.
fn audio_options(original_bytes: i64) -> Vec<QualityOption> {
    [
        ("audio_m4a", "M4A", "M4A", AudioFormat::M4aOriginal, original_bytes),
        ("audio_mp3_high", "MP3 320 kbps", "MP3", AudioFormat::Mp3High, 0),
        ("audio_mp3_compact", "MP3 128 kbps", "MP3 128k", AudioFormat::Mp3Compact, 0),
    ]
    .into_iter()
    .map(|(id, label, badge, format, bytes)| {
        let mut option = QualityOption::new(id, label, Category::Music).sized(bytes);
        option.short_badge = badge.into();
        option.audio_format = format;
        option
    })
    .collect()
}

pub fn image_option(id: String, url: &str, ext: Option<&str>, width: i32, height: i32, bytes: i64) -> QualityOption {
    let format = match ext.unwrap_or("").to_lowercase().as_str() {
        "jpeg" => "JPG".to_string(),
        other => other.to_uppercase(),
    };
    let label = if width > 0 && height > 0 { format!("{width}×{height}") } else { "Image".into() };
    let mut option = QualityOption::new(id, label, Category::Image).sized(bytes);
    option.short_badge = if format.is_empty() { "Image".into() } else { format.clone() };
    option.subtitle = format;
    option.direct_download_url = url.to_string();
    option
}

/// The streams the extractor would fetch for this choice, when each is one plain file that can be fetched directly.
/// `None` leaves the whole job to the extractor.
pub fn plain_streams<'a>(
    root: &'a Info,
    category: Category,
    audio: AudioFormat,
    format_id: Option<&str>,
    has_audio: bool,
) -> Option<Vec<&'a Info>> {
    let streams = root.primary().formats.as_deref()?;
    // The extractor lists streams from worst to best, and its "best audio" is the last one that fits
    let last_audio = |fits: &dyn Fn(&Info) -> bool| streams.iter().rev().find(|s| s.is_audio_only() && fits(s));
    let mp4a = |s: &Info| s.acodec.starts_with("mp4a");
    let m4a = |s: &Info| s.ext == "m4a";
    let any = |_: &Info| true;
    let chosen = match category {
        Category::Image => return None,
        Category::Music if audio == AudioFormat::M4aOriginal => {
            vec![last_audio(&m4a).or_else(|| last_audio(&mp4a)).or_else(|| last_audio(&any))?]
        }
        Category::Music => vec![last_audio(&any)?],
        Category::Video => {
            let id = format_id.filter(|id| !id.is_empty())?;
            let video = streams.iter().find(|s| s.format_id == id)?;
            if has_audio {
                vec![video]
            } else {
                vec![video, last_audio(&mp4a).or_else(|| last_audio(&m4a)).or_else(|| last_audio(&any))?]
            }
        }
    };
    let plain = |s: &&Info| {
        matches!(s.protocol.as_str(), "https" | "http")
            && is_http(&s.url)
            && s.cookies.is_empty()
            && !s.ext.is_empty()
            && s.format_id.chars().all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.'))
    };
    chosen.iter().all(plain).then_some(chosen)
}
