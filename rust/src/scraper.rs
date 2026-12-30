//! Finds real media addresses in a page's own markup. Nothing here is guessed or made up.

use crate::links::{self, is_http};
use crate::models::Category;
use crate::{http, regex};
use regex::Regex;
use serde::Deserialize;
use std::collections::hash_map::{Entry, HashMap};
use url::Url;

const MAX_HTML_BYTES: usize = 1_500_000;
const MAX_IMAGES: usize = 20;
const NON_CONTENT_WORDS: &[&str] = &[
    "favicon", "logo", "icon", "icons", "avatar", "avatars", "sprite", "sprites", "emoji", "pixel", "1x1", "blank",
    "spacer", "badge", "placeholder",
];
const PLAYABLE_EXT: &[&str] = &[
    "mp4", "m3u8", "mpd", "webm", "mov", "m4v", "mkv", "3gp", "mp3", "m4a", "aac", "wav", "ogg", "opus", "flac",
];

#[derive(Clone, Debug, PartialEq)]
pub struct ImageCandidate {
    pub url: String,
    pub width: i32,
    pub height: i32,
}

#[derive(Clone, Debug)]
pub struct Scraped {
    pub page_url: String,
    pub media_url: String,
    pub is_manifest: bool,
    pub category: Category,
    pub title: Option<String>,
    pub thumbnail_url: Option<String>,
    pub images: Vec<ImageCandidate>,
}

impl Scraped {
    pub fn has_media(&self) -> bool {
        !self.media_url.is_empty()
    }
}

pub fn resolve_redirect(url: &str) -> String {
    http::get(&links::normalize(url), "", Some((0, Some(0)))).map(|r| r.url).unwrap_or_else(|_| url.to_string())
}

pub fn scrape(url: &str) -> Option<Scraped> {
    let response = http::get_page(&links::normalize(url)).ok()?;
    if !response.is_success() {
        return None;
    }
    let page_url = response.url.clone();
    let mime = response.content_type();
    let title = || Some(links::friendly_title(&page_url, "", response.header("Content-Disposition")));

    if mime.starts_with("video/") || mime.starts_with("audio/") {
        return Some(Scraped {
            media_url: page_url.clone(),
            is_manifest: mime.contains("mpegurl") || mime.contains("dash+xml"),
            category: links::infer_category(&page_url, &mime),
            title: title(),
            thumbnail_url: None,
            images: Vec::new(),
            page_url,
        });
    }
    if mime.starts_with("image/") {
        return Some(Scraped {
            media_url: String::new(),
            is_manifest: false,
            category: Category::Image,
            title: title(),
            thumbnail_url: Some(page_url.clone()),
            images: vec![ImageCandidate { url: page_url.clone(), width: 0, height: 0 }],
            page_url,
        });
    }
    let html = response.read_up_to(MAX_HTML_BYTES).ok()?;
    extract_from_html(&page_url, &String::from_utf8_lossy(&html))
}

pub fn extract_from_html(page_url: &str, html: &str) -> Option<Scraped> {
    if html.trim().is_empty() {
        return None;
    }
    let meta = meta_tags(html);
    let title = meta
        .get("og:title")
        .or(meta.get("twitter:title"))
        .cloned()
        .or_else(|| regex!(r"(?i)<title[^>]*>([^<]+)</title>").captures(html).map(|c| c[1].to_string()))
        .map(|raw| decode_entities(&raw).trim().chars().take(120).collect::<String>())
        .filter(|t| !t.is_empty());
    let thumbnail_url = ["og:image:secure_url", "og:image", "twitter:image"]
        .iter()
        .find_map(|key| meta.get(*key))
        .and_then(|raw| resolve(page_url, &unescape(raw)))
        .filter(|u| is_http(u));

    let plain = unescape(html);
    let mut found: Vec<String> = Vec::new();

    // 1. Pinterest direct MP4, then HLS
    for pattern in [
        regex!(r#"(?i)https?://v[0-9]*\.pinimg\.com/videos/[^\s"'<>\\]+?\.mp4(?:\?[^\s"'<>\\]*)?"#),
        regex!(r#"(?i)https?://v[0-9]*\.pinimg\.com/videos/[^\s"'<>\\]+?\.m3u8(?:\?[^\s"'<>\\]*)?"#),
    ] {
        found.extend(pattern.find_iter(&plain).map(|m| m.as_str().to_string()));
    }

    // 2. Social and structured JSON keys
    let keys = regex!(
        r#"(?i)"(?:playable_url_quality_hd|playable_url|hd_src|sd_src|video_url|playAddr|contentUrl)"\s*:\s*"(https?://[^"]+)""#
    );
    found.extend(keys.captures_iter(&plain).map(|c| unescape(&c[1])).filter(|u| is_playable(u)));

    // 3. OpenGraph and Twitter tags; addresses without a media extension are kept for last
    let mut deferred = Vec::new();
    for key in [
        "og:video:secure_url",
        "og:video:url",
        "og:video",
        "twitter:player:stream",
        "og:audio:secure_url",
        "og:audio:url",
        "og:audio",
    ] {
        let Some(url) = meta.get(key).and_then(|raw| resolve(page_url, &unescape(raw))) else { continue };
        if has_playable_ext(&url) {
            found.push(url);
        } else if !is_page(&url) {
            deferred.push(url);
        }
    }

    // 4. HTML5 <video>, <audio>, <source>
    for tag in regex!(r#"(?i)<(?:video|audio|source)\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']"#).captures_iter(html) {
        let src = unescape(&tag[1]);
        if is_inline(&src) {
            continue;
        }
        found.extend(resolve(page_url, &src).filter(|u| !is_page(u)));
    }

    // 5. Direct media links anywhere in the page
    let direct = regex!(
        r#"(?i)https?://[^\s"'<>\\]+?\.(?:mp4|m3u8|mpd|webm|mov|m4v|mkv|mp3|m4a|aac|wav|ogg|opus|flac)(?:\?[^\s"'<>\\]*)?"#
    );
    found.extend(
        direct
            .find_iter(&plain)
            .map(|m| m.as_str().trim_end_matches(['.', ',', ';', ')', ']']).to_string())
            .filter(|u| {
                let lower = u.to_ascii_lowercase();
                !["favicon", "sprite", "blank.mp4"].iter().any(|word| lower.contains(word))
            }),
    );
    found.extend(deferred);

    let chosen = found.into_iter().find(|u| is_http(u));
    let images = images_in(page_url, html, &plain, &meta);
    let Some(media_url) = chosen else {
        let first = images.first()?.url.clone();
        return Some(Scraped {
            page_url: page_url.to_string(),
            media_url: String::new(),
            is_manifest: false,
            category: Category::Image,
            title,
            thumbnail_url: thumbnail_url.or(Some(first)),
            images,
        });
    };
    let lower = media_url.to_ascii_lowercase();
    let category = match links::infer_category(&media_url, "") {
        Category::Image => Category::Video,
        other => other,
    };
    Some(Scraped {
        page_url: page_url.to_string(),
        is_manifest: lower.contains(".m3u8") || lower.contains(".mpd"),
        media_url,
        category,
        title,
        thumbnail_url,
        images,
    })
}

fn images_in(page_url: &str, html: &str, plain: &str, meta: &HashMap<String, String>) -> Vec<ImageCandidate> {
    let mut images: Vec<ImageCandidate> = Vec::new();
    // Returns false once there is no room left. Pages can name thousands of pictures, and only the first few are used.
    let mut add = |raw: &str, width: i32, height: i32| -> bool {
        let full = images.len() >= MAX_IMAGES;
        if full && width <= 0 {
            return false;
        }
        let Some(url) = resolve(page_url, &unescape(raw)) else { return true };
        if !is_http(&url) || is_page_furniture(&url) {
            return true;
        }
        match images.iter_mut().find(|i| i.url == url) {
            Some(known) if known.width == 0 && width > 0 => (known.width, known.height) = (width, height),
            Some(_) => {}
            None if full => {}
            None => images.push(ImageCandidate { url, width, height }),
        }
        true
    };

    // Pinterest: the largest version of each pin that the page itself refers to
    let mut pins: Vec<(u32, &str)> = Vec::new();
    let mut known_pins: HashMap<&str, usize> = HashMap::new();
    let pin_pattern = regex!(
        r#"(?i)https?://i\.pinimg\.com/(originals|[0-9]+x(?:[0-9]+)?)/([^\s"'<>\\]+?\.(?:jpg|jpeg|png|webp|gif))"#
    );
    for pin in pin_pattern.captures_iter(plain) {
        let (Some(address), Some(size), Some(name)) = (pin.get(0), pin.get(1), pin.get(2)) else { continue };
        let size = size.as_str();
        let rank = if size.eq_ignore_ascii_case("originals") {
            u32::MAX
        } else {
            size.split(['x', 'X']).next().unwrap_or("").parse().unwrap_or(0)
        };
        match known_pins.entry(name.as_str()) {
            Entry::Occupied(known) => {
                let known = &mut pins[*known.get()];
                if rank > known.0 {
                    *known = (rank, address.as_str());
                }
            }
            Entry::Vacant(new) => {
                new.insert(pins.len());
                pins.push((rank, address.as_str()));
            }
        }
    }
    pins.sort_by_key(|pin| std::cmp::Reverse(pin.0));
    pins.iter().all(|pin| add(pin.1, 0, 0));

    let json_keys = regex!(
        r#"(?i)"(?:display_url|display_src|original_image_url|image_url|full_image|orig_url|media_url_https)"\s*:\s*"(https?://[^"]+)""#
    );
    json_keys.captures_iter(plain).all(|c| add(&c[1], 0, 0));
    for pattern in [
        regex!(r#"(?i)https?://pbs\.twimg\.com/media/[A-Za-z0-9_\-]+(?:\.(?:jpg|jpeg|png|webp))?(?:\?[^\s"'<>\\]*)?"#),
        regex!(r"(?i)https?://(?:i\.redd\.it|i\.imgur\.com)/[A-Za-z0-9_\-]+\.(?:jpg|jpeg|png|gif|webp)"),
    ] {
        pattern.find_iter(plain).all(|m| add(m.as_str(), 0, 0));
    }

    let number = |key: &str| meta.get(key).and_then(|v| v.trim().parse().ok()).unwrap_or(0);
    let (width, height) = (number("og:image:width"), number("og:image:height"));
    for key in ["og:image:secure_url", "og:image:url", "og:image"] {
        if let Some(url) = meta.get(key) {
            add(url, width, height);
        }
    }
    for key in ["twitter:image:src", "twitter:image"] {
        if let Some(url) = meta.get(key) {
            add(url, 0, 0);
        }
    }

    for tag in regex!(r"(?i)<(?:img|source)\b[^>]*>").find_iter(html) {
        let attrs = attributes(tag.as_str());
        let attr = |name: &str| attrs.iter().find(|(key, _)| key == name).map(|(_, value)| *value);
        let small = |name| attr(name).and_then(|v| v.parse::<i32>().ok()).is_some_and(|v| (1..120).contains(&v));
        if small("width") || small("height") {
            continue;
        }
        let src = attr("srcset")
            .or(attr("data-srcset"))
            .and_then(largest_in_srcset)
            .or(attr("data-src"))
            .or(attr("data-original"))
            .or(attr("src"));
        let Some(src) = src.filter(|s| !is_inline(s)) else { continue };
        let Some(url) = resolve(page_url, &unescape(src)) else { continue };
        if links::ext_from_url(&url).is_none_or(|ext| links::is_image_ext(&ext)) && !add(&url, 0, 0) {
            break;
        }
    }

    images
}

fn largest_in_srcset(srcset: &str) -> Option<&str> {
    let mut best: Option<(&str, f64)> = None;
    for part in srcset.split(',') {
        let mut pieces = part.split_whitespace();
        let (Some(url), Some(size)) = (pieces.next(), pieces.next()) else { continue };
        let Some(size) = size.strip_suffix(['w', 'x']).and_then(|n| n.parse::<f64>().ok()) else { continue };
        if best.is_none_or(|(_, most)| size > most) {
            best = Some((url, size));
        }
    }
    best.map(|(url, _)| url).or_else(|| srcset.split(',').next()?.split_whitespace().next())
}

/// Whole words in the path only, so "silicon.jpg" or a host like "pixels.com" is kept.
pub fn is_page_furniture(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    if links::ext_from_url(&lower).as_deref() == Some("svg") {
        return true;
    }
    let after_scheme = lower.split_once("://").map_or(lower.as_str(), |(_, rest)| rest);
    let path = after_scheme.split_once('/').map_or("", |(_, path)| path).split('?').next().unwrap_or("");
    path.starts_with("profile_images/")
        || path.split(|c: char| !c.is_ascii_alphanumeric()).any(|word| NON_CONTENT_WORDS.contains(&word))
}

fn meta_tags(html: &str) -> HashMap<String, String> {
    let mut tags = HashMap::new();
    for tag in regex!(r"(?i)<meta\b[^>]+>").find_iter(html) {
        let attrs = attributes(tag.as_str());
        let attr = |name: &str| attrs.iter().find(|(key, _)| key == name).map(|(_, value)| *value);
        let (Some(key), Some(content)) = (attr("property").or(attr("name")), attr("content")) else { continue };
        if !content.trim().is_empty() {
            tags.entry(key.to_ascii_lowercase()).or_insert_with(|| content.to_string());
        }
    }
    tags
}

fn attributes(tag: &str) -> Vec<(String, &str)> {
    let pattern: &Regex = regex!(r#"([A-Za-z_:][-A-Za-z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)')"#);
    pattern
        .captures_iter(tag)
        .map(|c| (c[1].to_ascii_lowercase(), c.get(2).or(c.get(3)).map_or("", |m| m.as_str())))
        .collect()
}

/// Undoes the JSON and HTML escapes that addresses are written with inside pages.
fn unescape(raw: &str) -> String {
    regex!(r"(?i)\\u002f|\\u0026|\\/|&amp;")
        .replace_all(raw.trim(), |c: &regex::Captures| {
            if c[0].ends_with(['f', 'F', '/']) { "/" } else { "&" }
        })
        .into_owned()
}

fn decode_entities(raw: &str) -> String {
    [
        ("&amp;", "&"),
        ("&quot;", "\""),
        ("&#39;", "'"),
        ("&#x27;", "'"),
        ("&apos;", "'"),
        ("&ndash;", "–"),
        ("&mdash;", "—"),
        ("&lt;", "<"),
        ("&gt;", ">"),
    ]
    .iter()
    .fold(raw.to_string(), |text, (from, to)| text.replace(from, to))
}

fn resolve(base: &str, candidate: &str) -> Option<String> {
    let candidate = candidate.trim();
    if candidate.is_empty() {
        return None;
    }
    if is_http(candidate) {
        return Some(candidate.to_string());
    }
    Url::parse(base).ok()?.join(candidate).ok().map(String::from)
}

fn is_inline(src: &str) -> bool {
    links::starts_with_ci(src, "data:") || links::starts_with_ci(src, "blob:")
}

fn has_playable_ext(url: &str) -> bool {
    links::ext_from_url(url).is_some_and(|ext| PLAYABLE_EXT.contains(&ext.as_str()))
}

fn is_page(url: &str) -> bool {
    links::ext_from_url(url).is_some_and(|ext| matches!(ext.as_str(), "html" | "htm" | "php" | "aspx"))
}

fn is_playable(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    is_http(url)
        && !is_page(url)
        && (has_playable_ext(url)
            || ["video", "media", "stream", "cdninstagram", "fbcdn", "pinimg", "tiktokcdn", "twimg"]
                .iter()
                .any(|word| lower.contains(word)))
}

// Pages that only add their images with JavaScript are opened off-screen by the app, which reports what it saw.

#[derive(Debug)]
pub struct Rendered {
    pub title: Option<String>,
    pub images: Vec<ImageCandidate>,
}

#[derive(Deserialize)]
struct RawRendered {
    #[serde(default)]
    t: Option<String>,
    #[serde(default)]
    i: Vec<RawImage>,
}

#[derive(Deserialize)]
struct RawImage {
    u: String,
    #[serde(default)]
    w: i32,
    #[serde(default)]
    h: i32,
}

/// The number of a post on X.
pub fn x_post(url: &str) -> Option<&str> {
    let post = regex!(r"(?i)^https?://(?:www\.|mobile\.)?(?:x|twitter)\.com/[^/]+/status/(\d+)").captures(url)?;
    post.get(1).map(|id| id.as_str())
}

/// The public embed page of a post is lighter than the full page and holds just that post.
pub fn page_to_render(url: &str) -> String {
    if let Some(post) = x_post(url) {
        return format!("https://platform.twitter.com/embed/Tweet.html?id={post}");
    }
    if let Some(post) = regex!(r"(?i)^https?://(?:www\.)?instagram\.com/(?:[^/]+/)?(?:p|reel)/([^/?#]+)").captures(url) {
        return format!("https://www.instagram.com/p/{}/embed/captioned/", &post[1]);
    }
    url.to_string()
}

pub fn parse_rendered(raw: &str) -> Option<Rendered> {
    let page: RawRendered = serde_json::from_str(raw).ok()?;
    let shown = page.i.into_iter().filter(|i| !is_page_furniture(&i.u)).map(|i| ImageCandidate { url: i.u, width: i.w, height: i.h });
    // The largest copy of each, in the order of the page
    let mut images: Vec<(String, ImageCandidate)> = Vec::new();
    for image in shown {
        let key = if image.url.contains("fbcdn.net/") || image.url.contains("cdninstagram.com/") {
            image.url.split('?').next().unwrap_or("").rsplit('/').next().unwrap_or("").to_string()
        } else {
            image.url.clone()
        };
        match images.iter_mut().find(|(known, _)| *known == key) {
            Some((_, known)) if image.width > known.width => *known = image,
            Some(_) => {}
            None => images.push((key, image)),
        }
    }
    Some(Rendered {
        title: page.t.map(|t| t.trim().chars().take(120).collect::<String>()).filter(|t| !t.is_empty()),
        images: images.into_iter().map(|(_, image)| image).collect(),
    })
}

/// X serves its images resized; the original has the same address with name=orig. Checked before use.
pub fn full_size_variant(url: &str) -> Option<String> {
    if !links::starts_with_ci(url, "https://pbs.twimg.com/media/") {
        return None;
    }
    let full = regex!(r"([?&]name=)[^&]+").replace_all(url, "${1}orig").into_owned();
    (full != url).then_some(full)
}
