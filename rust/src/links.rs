//! Everything that can be worked out from a link, a header or a file name without going online.

use crate::models::{AudioFormat, Category};
use regex::Regex;
use std::sync::OnceLock;
use url::Url;

pub const USER_AGENT: &str = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

/// Compiles a pattern once and keeps it.
#[macro_export]
macro_rules! regex {
    ($pattern:expr) => {{
        static CELL: std::sync::OnceLock<regex::Regex> = std::sync::OnceLock::new();
        CELL.get_or_init(|| regex::Regex::new($pattern).expect("valid pattern"))
    }};
}

const AUDIO_EXT: &[&str] = &["mp3", "m4a", "wav", "ogg", "flac", "aac", "opus"];
const VIDEO_EXT: &[&str] = &["mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp"];
const MANIFEST_EXT: &[&str] = &["m3u8", "mpd", "ism"];
const IMAGE_EXT: &[&str] = &["jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif"];

const PLATFORMS: &[(&str, &str)] = &[
    ("youtube.com", "YouTube"),
    ("youtu.be", "YouTube"),
    ("tiktok.com", "TikTok"),
    ("instagram.com", "Instagram"),
    ("instagr.am", "Instagram"),
    ("ddinstagram.com", "Instagram"),
    ("facebook.com", "Facebook"),
    ("fb.watch", "Facebook"),
    ("fb.com", "Facebook"),
    ("twitter.com", "X"),
    ("x.com", "X"),
    ("t.co", "X"),
    ("threads.net", "Threads"),
    ("threads.com", "Threads"),
    ("reddit.com", "Reddit"),
    ("redd.it", "Reddit"),
    ("vimeo.com", "Vimeo"),
    ("soundcloud.com", "SoundCloud"),
    ("twitch.tv", "Twitch"),
    ("dailymotion.com", "Dailymotion"),
    ("dai.ly", "Dailymotion"),
    ("pin.it", "Pinterest"),
    ("bilibili.com", "Bilibili"),
    ("b23.tv", "Bilibili"),
    ("bandcamp.com", "Bandcamp"),
    ("streamable.com", "Streamable"),
    ("rumble.com", "Rumble"),
    ("tumblr.com", "Tumblr"),
    ("linkedin.com", "LinkedIn"),
    ("lnkd.in", "LinkedIn"),
    ("imgur.com", "Imgur"),
    ("vk.com", "VK"),
    ("vkvideo.ru", "VK"),
    ("snapchat.com", "Snapchat"),
    ("bsky.app", "Bluesky"),
];

const SHORT_HOSTS: &[&str] = &[
    "pin.it", "vm.tiktok.com", "vt.tiktok.com", "fb.watch", "t.co", "bit.ly", "tinyurl.com", "lnkd.in", "redd.it",
    "on.soundcloud.com", "b23.tv", "dai.ly",
];

pub fn starts_with_ci(text: &str, prefix: &str) -> bool {
    text.get(..prefix.len()).is_some_and(|start| start.eq_ignore_ascii_case(prefix))
}

pub fn is_http(url: &str) -> bool {
    starts_with_ci(url, "http://") || starts_with_ci(url, "https://")
}

fn on_domain(host: &str, domain: &str) -> bool {
    host == domain || host.strip_suffix(domain).is_some_and(|rest| rest.ends_with('.'))
}

fn parse(url: &str) -> Option<Url> {
    Url::parse(&normalize(url)).ok()
}

fn host_of(url: &str) -> String {
    parse(url).and_then(|u| u.host_str().map(str::to_ascii_lowercase)).unwrap_or_default()
}

pub fn extract_url(text: &str) -> Option<String> {
    extract_urls(text).into_iter().next()
}

/// Every link in a text, each once, in the order they appear. Links pasted right after each other are told apart.
pub fn extract_urls(text: &str) -> Vec<String> {
    let mut found: Vec<String> = Vec::new();
    for run in regex!(r#"(?i)https?://[^\s<>"']+"#).find_iter(text) {
        let run = run.as_str();
        let mut starts: Vec<usize> = regex!(r"(?i)https?://").find_iter(run).map(|m| m.start()).collect();
        starts.retain(|at| *at == 0 || !is_nested(&run[..*at], &run[*at..]));
        starts.push(run.len());
        for part in starts.windows(2) {
            let url = run[part[0]..part[1]].trim_end_matches(['.', ',', ';', '!', ')', ']', '|']).to_string();
            if has_host(&url) && !found.contains(&url) {
                found.push(url);
            }
        }
    }
    if found.len() > 1 {
        // TikTok Lite adds an invitation to install it to every link it shares
        found.retain(|url| !regex!(r"(?i)^https?://(?:www\.)?tiktok\.com/tiktoklite/?$").is_match(url));
    }
    found
}

/// Tells an address inside another one, as in `?u=https://…`, from two links without a space between them.
fn is_nested(before: &str, link: &str) -> bool {
    if before.ends_with('/') {
        return platform_of(before) == "Web" || platform_of(link) == "Web";
    }
    // A value that ends with an equals sign is complete; a name that does is waiting for one
    let last_field = before.rsplit(['?', '&', '#']).next().unwrap_or("");
    before.ends_with([':', '?', '&', '#']) || (before.ends_with('=') && last_field.matches('=').count() == 1)
}

fn platform_of(link: &str) -> &'static str {
    let host = Url::parse(link).ok().and_then(|u| u.host_str().map(str::to_ascii_lowercase)).unwrap_or_default();
    platform_on(&host)
}

pub fn normalize(input: &str) -> String {
    let trimmed = input.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    if let Some(url) = extract_url(trimmed) {
        return url;
    }
    if is_http(trimmed) {
        trimmed.to_string()
    } else {
        format!("https://{trimmed}")
    }
}

pub fn is_valid(input: &str) -> bool {
    let normalized = normalize(input);
    !normalized.is_empty() && !normalized.chars().any(char::is_whitespace) && has_host(&normalized)
}

fn has_host(url: &str) -> bool {
    Url::parse(url).is_ok_and(|u| {
        matches!(u.scheme(), "http" | "https") && u.host_str().is_some_and(|h| h.contains('.') || h == "localhost")
    })
}

pub fn platform(url: &str) -> &'static str {
    platform_on(&host_of(url))
}

fn platform_on(host: &str) -> &'static str {
    if host.contains("pinterest.") {
        return "Pinterest";
    }
    PLATFORMS.iter().find(|(domain, _)| on_domain(host, domain)).map_or("Web", |(_, name)| name)
}

pub fn is_short_or_share(url: &str) -> bool {
    let host = host_of(url);
    if SHORT_HOSTS.iter().any(|short| on_domain(&host, short)) {
        return true;
    }
    let path = parse(url).map(|u| u.path().to_ascii_lowercase()).unwrap_or_default();
    ["/share/r/", "/share/v/", "/share/p/", "/share/reel/"].iter().any(|part| path.contains(part))
}

pub fn origin_referer(url: &str) -> String {
    parse(url)
        .and_then(|u| u.host_str().map(|host| format!("{}://{}/", u.scheme(), host)))
        .unwrap_or_default()
}

pub fn ext_from_mime(content_type: &str) -> Option<&'static str> {
    let mime = content_type.split(';').next().unwrap_or("").trim().to_ascii_lowercase();
    Some(match mime.as_str() {
        "video/mp4" | "video/mp2t" => "mp4",
        "video/webm" => "webm",
        "video/x-matroska" => "mkv",
        "video/quicktime" => "mov",
        "video/3gpp" => "3gp",
        "audio/mpeg" | "audio/mp3" => "mp3",
        "audio/mp4" | "audio/x-m4a" | "audio/aac" => "m4a",
        "audio/ogg" => "ogg",
        "audio/opus" => "opus",
        "audio/wav" | "audio/x-wav" => "wav",
        "audio/flac" => "flac",
        "image/gif" => "gif",
        "image/jpeg" | "image/jpg" | "image/pjpeg" => "jpg",
        "image/png" => "png",
        "image/webp" => "webp",
        "image/avif" => "avif",
        "image/heic" => "heic",
        "image/heif" => "heif",
        "image/bmp" | "image/x-ms-bmp" => "bmp",
        _ => return None,
    })
}

/// The type a file is stored and shared as.
pub fn mime_for_ext(ext: &str, category: Category) -> &'static str {
    match ext.to_ascii_lowercase().as_str() {
        "mp4" | "m4v" => "video/mp4",
        "webm" => "video/webm",
        "mkv" => "video/x-matroska",
        "mov" => "video/quicktime",
        "mp3" => "audio/mpeg",
        "m4a" => "audio/mp4",
        "wav" => "audio/wav",
        "ogg" | "opus" => "audio/ogg",
        "flac" => "audio/flac",
        "jpg" | "jpeg" => "image/jpeg",
        "png" => "image/png",
        "webp" => "image/webp",
        "gif" => "image/gif",
        "bmp" => "image/bmp",
        "heic" => "image/heic",
        "heif" => "image/heif",
        "avif" => "image/avif",
        _ => match category {
            Category::Image => "image/*",
            Category::Music => "audio/*",
            Category::Video => "video/*",
        },
    }
}

pub fn youtube_id(url: &str) -> Option<String> {
    let parsed = parse(url)?;
    let host = parsed.host_str()?.to_ascii_lowercase();
    let mut segments = parsed.path().split('/').filter(|s| !s.is_empty());
    let candidate = if on_domain(&host, "youtu.be") {
        segments.next().map(str::to_string)
    } else if on_domain(&host, "youtube.com") {
        query_param(parsed.as_str(), "v").filter(|v| !v.trim().is_empty()).or_else(|| {
            let kind = segments.next()?.to_ascii_lowercase();
            let id = segments.next()?;
            matches!(kind.as_str(), "shorts" | "embed" | "live" | "v").then(|| id.to_string())
        })
    } else {
        None
    };
    candidate.filter(|id| regex!("^[A-Za-z0-9_-]{6,20}$").is_match(id))
}

pub fn quick_thumbnail(url: &str) -> String {
    youtube_id(url).map(|id| format!("https://i.ytimg.com/vi/{id}/mqdefault.jpg")).unwrap_or_default()
}

pub fn fallback_thumbnail(url: &str) -> String {
    youtube_id(url).map(|id| format!("https://i.ytimg.com/vi/{id}/hqdefault.jpg")).unwrap_or_default()
}

fn is_one_of(ext: &str, list: &[&str]) -> bool {
    list.iter().any(|known| known.eq_ignore_ascii_case(ext))
}

pub fn is_audio_ext(ext: &str) -> bool {
    is_one_of(ext, AUDIO_EXT)
}

pub fn is_image_ext(ext: &str) -> bool {
    is_one_of(ext, IMAGE_EXT)
}

pub fn is_video_ext(ext: &str) -> bool {
    is_one_of(ext, VIDEO_EXT)
}

pub fn is_manifest_ext(ext: &str) -> bool {
    is_one_of(ext, MANIFEST_EXT)
}

pub fn is_direct_media(url: &str) -> bool {
    ext_from_url(url).is_some_and(|e| is_audio_ext(&e) || is_image_ext(&e) || is_one_of(&e, VIDEO_EXT))
}

pub fn needs_extractor(url: &str, wanted: Category) -> bool {
    let ext = ext_from_url(url).unwrap_or_default();
    is_manifest_ext(&ext)
        || platform(url) != "Web"
        || !is_direct_media(url)
        || (wanted == Category::Music && !is_audio_ext(&ext))
}

pub fn audio_selector(format: AudioFormat) -> &'static str {
    match format {
        AudioFormat::M4aOriginal => "ba[ext=m4a]/ba[acodec^=mp4a]/ba/b",
        _ => "ba/b",
    }
}

pub fn video_selector(max_short_side: Option<i32>, format_id: Option<&str>, has_audio: bool) -> String {
    let fallback = match max_short_side.filter(|h| *h > 0) {
        None => "bv*[vcodec^=avc]+ba[acodec^=mp4a]/bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b".to_string(),
        Some(h) => {
            let tall = h * 16 / 9 + 64;
            [
                format!("bv*[height<={h}][vcodec^=avc]+ba[acodec^=mp4a]"),
                format!("bv*[width<={h}][height<={tall}][vcodec^=avc]+ba[acodec^=mp4a]"),
                format!("bv*[height<={h}][ext=mp4]+ba[ext=m4a]"),
                format!("bv*[width<={h}][height<={tall}][ext=mp4]+ba[ext=m4a]"),
                format!("b[height<={h}][ext=mp4]"),
                format!("b[width<={h}][height<={tall}][ext=mp4]"),
                format!("bv*[height<={h}]+ba"),
                format!("bv*[width<={h}][height<={tall}]+ba"),
                format!("b[height<={h}]"),
                format!("b[width<={h}]"),
                "bv*+ba".into(),
                "b".into(),
            ]
            .join("/")
        }
    };
    match format_id.filter(|id| !id.trim().is_empty()) {
        None => fallback,
        Some(id) if has_audio => format!("{id}/{fallback}"),
        Some(id) => format!("{id}+ba[acodec^=mp4a]/{id}+ba[ext=m4a]/{id}+ba/{fallback}"),
    }
}

/// Safe as a file name on Android: no reserved characters and well under the 255-byte limit.
pub fn sanitize_file_name(title: &str, fallback: &str) -> String {
    let spaced = regex!(r#"[\\/:*?"<>|\x00-\x1F]"#).replace_all(title, " ");
    let joined = spaced.split_whitespace().collect::<Vec<_>>().join(" ");
    let mut name = String::new();
    for ch in joined.trim_end_matches(['.', ' ']).chars().take(80) {
        if name.len() + ch.len_utf8() > 200 {
            break;
        }
        name.push(ch);
    }
    if name.trim().is_empty() {
        fallback.to_string()
    } else {
        name
    }
}

fn without_query(url: &str) -> &str {
    url.split(['#', '?']).next().unwrap_or("")
}

pub fn ext_from_url(url: &str) -> Option<String> {
    let (_, segment) = without_query(url).rsplit_once('/')?;
    let (_, ext) = segment.rsplit_once('.')?;
    (!ext.is_empty() && ext.chars().count() <= 5).then(|| ext.to_lowercase())
}

/// Extension of a server-suggested file name, when it looks like a real one.
pub fn ext_from_name(name: &str) -> Option<String> {
    let (_, ext) = name.rsplit_once('.')?;
    (2..=5).contains(&ext.chars().count()).then(|| ext.to_lowercase())
}

pub fn infer_category(url: &str, content_type: &str) -> Category {
    let mime = content_type.to_ascii_lowercase();
    if mime.starts_with("audio/") {
        return Category::Music;
    }
    if mime.starts_with("video/") {
        return Category::Video;
    }
    if mime.starts_with("image/") {
        return Category::Image;
    }
    let ext = ext_from_url(url).unwrap_or_default();
    if is_image_ext(&ext) {
        return Category::Image;
    }
    if is_audio_ext(&ext) {
        return Category::Music;
    }
    if is_one_of(&ext, VIDEO_EXT) {
        return Category::Video;
    }
    let lower = url.to_ascii_lowercase();
    if ["music.youtube.com", "soundcloud.com", "bandcamp.com"].iter().any(|site| lower.contains(site)) {
        return Category::Music;
    }
    Category::Video
}

pub fn friendly_title(url: &str, preferred: &str, disposition: Option<&str>) -> String {
    if !preferred.trim().is_empty() {
        return preferred.trim().to_string();
    }
    if let Some(name) = disposition.and_then(disposition_filename) {
        let cleaned = clean_stem(&name);
        if !cleaned.is_empty() {
            return cleaned;
        }
    }
    let segment = without_query(url).rsplit_once('/').map_or("", |(_, last)| last);
    let segment = regex!("%[0-9A-Fa-f]{2}").replace_all(segment, " ");
    let raw = if !segment.trim().is_empty() && segment != "watch" && segment != "download" {
        segment.into_owned()
    } else {
        ["v", "title", "name"].iter().find_map(|key| query_param(url, key)).unwrap_or_default()
    };
    let cleaned = clean_stem(&raw);
    if !cleaned.is_empty() {
        return cleaned;
    }
    match platform(url) {
        "Web" => "Saved Video Clip".into(),
        name => format!("{name} Media"),
    }
}

pub fn disposition_filename(header: &str) -> Option<String> {
    if let Some(found) = regex!(r"filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;]+)").captures(header) {
        let raw = found[1].trim().trim_matches('"');
        return Some(percent_decode(raw));
    }
    regex!(r#"(?i)filename\s*=\s*"?([^";]+)"?"#).captures(header).map(|found| found[1].trim().to_string())
}

fn percent_decode(raw: &str) -> String {
    let bytes = raw.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        let hex = raw.get(i + 1..i + 3).and_then(|h| u8::from_str_radix(h, 16).ok());
        match hex {
            Some(byte) if bytes[i] == b'%' => {
                out.push(byte);
                i += 3;
            }
            _ => {
                out.push(bytes[i]);
                i += 1;
            }
        }
    }
    String::from_utf8_lossy(&out).into_owned()
}

pub fn format_bytes(bytes: i64) -> String {
    if bytes <= 0 {
        return "0.0 MB".into();
    }
    let kb = bytes as f64 / 1024.0;
    let mb = kb / 1024.0;
    let gb = mb / 1024.0;
    if gb >= 1.0 {
        format!("{gb:.1} GB")
    } else if mb >= 0.1 {
        format!("{mb:.1} MB")
    } else {
        format!("{:.0} KB", kb.max(1.0))
    }
}

fn query_param(url: &str, key: &str) -> Option<String> {
    let query = url.split_once('?')?.1.split('#').next()?;
    query
        .split('&')
        .filter_map(|pair| pair.split_once('='))
        .find(|(name, _)| name.eq_ignore_ascii_case(key))
        .map(|(_, value)| value.replace('+', " "))
}

fn clean_stem(raw: &str) -> String {
    static EXT: OnceLock<Regex> = OnceLock::new();
    let no_ext = EXT.get_or_init(|| Regex::new(r"\.[A-Za-z0-9]{2,5}$").expect("valid pattern")).replace(raw, "");
    let spaced = no_ext.replace(['_', '-', '.', '+'], " ");
    let words: Vec<String> = spaced
        .split_whitespace()
        .map(|word| {
            let mut chars = word.chars();
            chars.next().map(|first| first.to_uppercase().chain(chars).collect()).unwrap_or_default()
        })
        .collect();
    words.join(" ").chars().take(48).collect()
}

/// Posts on sites where the extractor or `posts` reads every file. What their page shows beside that is only a cover.
pub fn is_known_post(url: &str) -> bool {
    regex!(
        r"(?i)^https?://(?:[a-z0-9-]+\.)*(?:instagram\.com/(?:[^/]+/)?(?:p|reels?|tv)/[^/?#]+|tiktok\.com/@[^/]*/(?:video|photo)/\d+|bsky\.app/profile/[^/]+/post/[^/?#]+|youtube\.com/(?:watch|shorts/|live/|playlist)|youtu\.be/[^/?#]+)"
    )
    .is_match(url)
}
