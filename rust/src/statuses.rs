//! WhatsApp statuses: finds the ones the phone already holds, inside the folders the user gave access to.

use crate::engine::Host;
use crate::links;
use crate::models::Category;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;

const STATUS_FOLDER: &str = ".Statuses";

/// Every folder that can lie between shared storage and the statuses. Nothing else is opened.
const WAY_THERE: &[&str] =
    &["Android", "media", "com.whatsapp", "com.whatsapp.w4b", "WhatsApp", "WhatsApp Business", "accounts", "Media"];

/// One file or folder, as Android lists it.
#[derive(Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Entry {
    pub id: String,
    pub uri: String,
    pub name: String,
    pub is_folder: bool,
    pub size: i64,
    pub modified_ms: i64,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Status {
    pub uri: String,
    pub name: String,
    pub category: Category,
    pub modified_ms: i64,
    /// Marks the saved copy, so a status is recognised even after access is given again.
    pub source: String,
}

pub fn category(name: &str) -> Option<Category> {
    let ext = links::ext_from_name(name)?;
    if links::is_image_ext(&ext) {
        Some(Category::Image)
    } else if links::is_video_ext(&ext) {
        Some(Category::Video)
    } else {
        links::is_audio_ext(&ext).then_some(Category::Music)
    }
}

pub fn source(name: &str) -> String {
    format!("whatsapp:{name}")
}

/// Newest first. None when the folders hold no status folder at all.
pub fn list(host: &dyn Host, trees: &[&str]) -> Option<Vec<Status>> {
    let mut files = Vec::new();
    let mut found = false;
    for tree in trees {
        found |= collect(host, tree, "", tree.ends_with(STATUS_FOLDER), false, &mut files);
    }
    if !found {
        return None;
    }
    let mut seen = HashSet::new();
    let mut statuses: Vec<Status> = files
        .into_iter()
        .filter(|file| !file.is_folder && file.size > 0)
        .filter_map(|file| {
            let category = category(&file.name)?;
            let source = source(&file.name);
            seen.insert(source.clone()).then_some(Status {
                uri: file.uri,
                name: file.name,
                category,
                modified_ms: file.modified_ms,
                source,
            })
        })
        .collect();
    statuses.sort_by_key(|status| std::cmp::Reverse(status.modified_ms));
    Some(statuses)
}

fn collect(host: &dyn Host, tree: &str, folder: &str, holds_statuses: bool, in_accounts: bool, files: &mut Vec<Entry>) -> bool {
    let Some(entries) = host.list_folder(tree, folder) else { return false };
    if holds_statuses {
        files.extend(entries);
        return true;
    }
    let mut found = false;
    for entry in entries.iter().filter(|entry| entry.is_folder) {
        let name = entry.name.as_str();
        // With several accounts, each has a folder with a number for a name
        let account = in_accounts && name.bytes().all(|b| b.is_ascii_digit());
        if name == STATUS_FOLDER || account || WAY_THERE.contains(&name) {
            found |= collect(host, tree, &entry.id, name == STATUS_FOLDER, name == "accounts", files);
        }
    }
    found
}
