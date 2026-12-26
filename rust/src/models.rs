//! Data shared by the engine and the app. Field names match the state file of version 1.0.0.

use crate::links;
use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "UPPERCASE")]
pub enum Category {
    Video,
    Music,
    Image,
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq, Eq, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum VideoQuality {
    #[default]
    ClearHd,
    SmallerFile,
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ThemeMode {
    Light,
    Dusk,
    Dark,
    Black,
}

impl VideoQuality {
    pub fn max_short_side(self) -> i32 {
        match self {
            VideoQuality::ClearHd => 1080,
            VideoQuality::SmallerFile => 480,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq, Eq, Default)]
#[serde(rename_all = "UPPERCASE")]
pub enum Status {
    #[default]
    Active,
    Paused,
    Failed,
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum AudioFormat {
    #[serde(rename = "M4A_ORIGINAL")]
    M4aOriginal,
    #[default]
    #[serde(rename = "MP3_HIGH")]
    Mp3High,
    #[serde(rename = "MP3_COMPACT")]
    Mp3Compact,
}

impl AudioFormat {
    pub fn ext(self) -> &'static str {
        match self {
            AudioFormat::M4aOriginal => "m4a",
            _ => "mp3",
        }
    }
}

fn yes() -> bool {
    true
}

fn unknown_eta() -> i64 {
    -1
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Transfer {
    pub id: String,
    pub title: String,
    pub source_url: String,
    pub category: Category,
    #[serde(default)]
    pub video_quality: VideoQuality,
    #[serde(default)]
    pub progress_percent: i32,
    #[serde(default)]
    pub downloaded_bytes: i64,
    #[serde(default)]
    pub total_bytes: i64,
    #[serde(default = "unknown_eta")]
    pub eta_seconds: i64,
    #[serde(default)]
    pub status: Status,
    #[serde(default)]
    pub status_phase: Option<String>,
    #[serde(default)]
    pub waiting_for_wifi: bool,
    #[serde(default)]
    pub local_file_path: String,
    #[serde(default)]
    pub thumbnail_url: String,
    #[serde(default)]
    pub thumbnail_path: String,
    #[serde(default)]
    pub quality_label: String,
    #[serde(default)]
    pub speed_bytes_per_sec: i64,
    #[serde(default)]
    pub audio_format: AudioFormat,
    #[serde(default)]
    pub max_short_side: Option<i32>,
    #[serde(default)]
    pub format_id: Option<String>,
    #[serde(default = "yes")]
    pub has_audio_track: bool,
    #[serde(default)]
    pub direct_media_url: String,
    #[serde(default)]
    pub extraction_url: String,
    #[serde(default)]
    pub referer_url: String,
    #[serde(default)]
    pub info_json_path: String,
    #[serde(default)]
    pub error_message: Option<String>,
    #[serde(default)]
    pub created_at_ms: i64,
    #[serde(default)]
    pub direct_as_is: bool,
    /// Which part of a post with several videos this is, counted from 1. 0 when the link is the video itself.
    #[serde(default)]
    pub part: usize,
}

pub const FINISHING: &str = "Finishing up";
/// Only a few downloads run at the same time; this one starts when another is done.
pub const QUEUED: &str = "Waiting";
pub const PREPARING: &str = "Preparing link...";
pub const STARTING: &str = "Starting download...";
pub const RETRY_MESSAGE: &str = "Could not save — tap Resume to retry";

impl Transfer {
    pub fn status_text(&self) -> String {
        let prefix = if self.quality_label.trim().is_empty() {
            String::new()
        } else {
            format!("{} • ", self.quality_label)
        };
        let percent = self.progress_percent;
        let phase = self.status_phase.as_deref().unwrap_or("");
        match self.status {
            Status::Paused if self.waiting_for_wifi => "Waiting for Wi-Fi".into(),
            Status::Paused => format!("{prefix}Paused ({percent}%)"),
            Status::Failed => self.error_message.clone().unwrap_or_else(|| RETRY_MESSAGE.into()),
            Status::Active if phase == QUEUED => format!("{prefix}{QUEUED}"),
            Status::Active => {
                if !phase.trim().is_empty() && percent == 0 {
                    return format!("{prefix}{phase}");
                }
                if phase == FINISHING {
                    return format!("{prefix}Almost ready ({percent}%)");
                }
                let speed = if self.speed_bytes_per_sec > 0 {
                    format!(" • {}/s", links::format_bytes(self.speed_bytes_per_sec))
                } else {
                    String::new()
                };
                if percent == 0 && self.total_bytes <= 0 && self.downloaded_bytes > 0 {
                    let done = links::format_bytes(self.downloaded_bytes);
                    return format!("{prefix}Grabbing • {done}{speed}");
                }
                let word = match percent {
                    i32::MIN..=14 => "Starting",
                    45..=60 => "Halfway done",
                    85.. => "Almost ready",
                    _ => "Grabbing",
                };
                format!("{prefix}{word} ({percent}%){speed}")
            }
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct QualityOption {
    pub id: String,
    pub label: String,
    pub short_badge: String,
    pub subtitle: String,
    pub category: Category,
    #[serde(default)]
    pub max_short_side: Option<i32>,
    #[serde(default)]
    pub format_id: Option<String>,
    #[serde(default = "yes")]
    pub has_audio_track: bool,
    #[serde(default)]
    pub estimated_size_bytes: i64,
    #[serde(default)]
    pub audio_format: AudioFormat,
    #[serde(default)]
    pub direct_download_url: String,
    #[serde(default)]
    pub size_badge_text: String,
}

impl QualityOption {
    pub fn new(id: impl Into<String>, label: impl Into<String>, category: Category) -> Self {
        let label = label.into();
        QualityOption {
            id: id.into(),
            short_badge: label.clone(),
            label,
            subtitle: String::new(),
            category,
            max_short_side: None,
            format_id: None,
            has_audio_track: true,
            estimated_size_bytes: 0,
            audio_format: AudioFormat::default(),
            direct_download_url: String::new(),
            size_badge_text: String::new(),
        }
    }

    pub fn sized(mut self, bytes: i64) -> Self {
        self.estimated_size_bytes = bytes.max(0);
        self.size_badge_text = if bytes > 0 { links::format_bytes(bytes) } else { String::new() };
        self
    }
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct Analysis {
    pub url: String,
    pub resolved_url: String,
    pub title: String,
    pub platform: String,
    pub thumbnail_url: String,
    pub duration_seconds: i32,
    pub is_inspecting: bool,
    pub is_direct_file: bool,
    pub direct_file_url: String,
    pub scraped_media_url: String,
    pub scraped_is_manifest: bool,
    pub scraped_referer: String,
    pub info_json_path: String,
    pub video_options: Vec<QualityOption>,
    pub audio_options: Vec<QualityOption>,
    pub image_options: Vec<QualityOption>,
    pub error_message: Option<String>,
    pub part: usize,
    /// Everything in a post or list with more than one file, each ready to be downloaded on its own.
    pub items: Vec<Analysis>,
    /// False when the files came from a web page that may hold more than the user is after.
    pub is_post: bool,
    /// The type to show first and the choice to preselect per type, worked out for the current settings.
    pub default_category: Option<Category>,
    pub default_video_option: String,
    pub default_audio_option: String,
    pub default_image_option: String,
}

impl Analysis {
    pub fn options_for(&self, category: Category) -> &[QualityOption] {
        match category {
            Category::Video => &self.video_options,
            Category::Music => &self.audio_options,
            Category::Image => &self.image_options,
        }
    }

    pub fn has_options(&self) -> bool {
        !(self.items.is_empty() && self.video_options.is_empty() && self.audio_options.is_empty() && self.image_options.is_empty())
    }

    pub fn with_defaults(mut self, quality: VideoQuality) -> Self {
        self.items = self.items.into_iter().map(|item| item.with_defaults(quality)).collect();
        let from_link = links::infer_category(&self.resolved_url, "");
        self.default_category = [from_link, Category::Video, Category::Music, Category::Image]
            .into_iter()
            .find(|c| !self.options_for(*c).is_empty());
        let ceiling = quality.max_short_side();
        self.default_video_option = self
            .video_options
            .iter()
            .find(|o| o.max_short_side.is_some_and(|s| s <= ceiling))
            .or(self.video_options.last())
            .map(|o| o.id.clone())
            .unwrap_or_default();
        self.default_audio_option = self
            .audio_options
            .iter()
            .find(|o| o.audio_format == AudioFormat::Mp3High)
            .or(self.audio_options.first())
            .map(|o| o.id.clone())
            .unwrap_or_default();
        self.default_image_option = self.image_options.first().map(|o| o.id.clone()).unwrap_or_default();
        self
    }
}

/// One file the user picked.
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Choice {
    pub analysis: Analysis,
    pub category: Category,
    pub option_id: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct SavedItem {
    pub id: String,
    pub title: String,
    pub category: Category,
    pub size_label: String,
    pub size_bytes: i64,
    pub format_label: String,
    pub date_label: String,
    pub saved_timestamp_ms: i64,
    pub source_url: String,
    pub local_file_path: String,
    pub duration_seconds: i32,
    #[serde(default)]
    pub is_favorite: bool,
    #[serde(default)]
    pub platform: String,
    #[serde(default)]
    pub resolution: String,
    #[serde(default)]
    pub media_store_uri: Option<String>,
    #[serde(default)]
    pub thumbnail_url: String,
    #[serde(default)]
    pub thumbnail_path: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct Settings {
    pub wifi_only: bool,
    pub auto_paste_links: bool,
    pub keep_music_playing: bool,
    pub video_quality: VideoQuality,
    pub notify_when_saved: bool,
    pub dark_mode: bool,
    /// Unset until the user picks one; `dark_mode` decides until then.
    pub theme: Option<ThemeMode>,
    pub dynamic_color: bool,
    pub auto_scroll: bool,
}

impl Default for Settings {
    fn default() -> Self {
        Settings {
            wifi_only: true,
            auto_paste_links: true,
            keep_music_playing: true,
            video_quality: VideoQuality::ClearHd,
            notify_when_saved: true,
            dark_mode: false,
            theme: None,
            dynamic_color: false,
            auto_scroll: false,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct AppState {
    pub settings: Settings,
    pub saved_items: Vec<SavedItem>,
    pub active_transfers: Vec<Transfer>,
}

/// What the app needs to draw a running download. Smaller than the stored record.
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TransferView<'a> {
    id: &'a str,
    title: &'a str,
    source_url: &'a str,
    category: Category,
    progress_percent: i32,
    status: Status,
    status_phase: Option<&'a str>,
    local_file_path: &'a str,
    thumbnail_url: &'a str,
    thumbnail_path: &'a str,
    status_text: String,
}

impl<'a> From<&'a Transfer> for TransferView<'a> {
    fn from(t: &'a Transfer) -> Self {
        TransferView {
            id: &t.id,
            title: &t.title,
            source_url: &t.source_url,
            category: t.category,
            progress_percent: t.progress_percent,
            status: t.status,
            status_phase: t.status_phase.as_deref(),
            local_file_path: &t.local_file_path,
            thumbnail_url: &t.thumbnail_url,
            thumbnail_path: &t.thumbnail_path,
            status_text: t.status_text(),
        }
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct StateView<'a> {
    pub settings: &'a Settings,
    pub saved_items: &'a [SavedItem],
    pub active_transfers: Vec<TransferView<'a>>,
}
