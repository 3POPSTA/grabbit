//! Posts with several photos, on sites that list them openly. The extractor only knows about videos there.

use crate::links;
use crate::models::Category;
use crate::{http, regex};
use serde::de::DeserializeOwned;
use serde::Deserialize;

const MAX_PAGE_BYTES: usize = 4 << 20;
/// Identifies Imgur's own website. Every visitor's browser sends it.
const IMGUR_CLIENT: &str = "546c25a59c58ad7";

#[derive(Debug, Clone, PartialEq)]
pub struct Media {
    pub url: String,
    pub thumbnail_url: String,
    pub category: Category,
    pub width: i32,
    pub height: i32,
    pub bytes: i64,
}

#[derive(Debug, Clone, PartialEq, Default)]
pub struct Post {
    pub title: String,
    /// In the order of the post.
    pub media: Vec<Media>,
}

/// None when the link is not such a post, or the site did not answer as expected.
pub fn read(url: &str) -> Option<Post> {
    let post = if regex!(r"(?i)^https?://(?:www\.|m\.)?tiktok\.com/@[^/]*/photo/\d+").is_match(url) {
        tiktok(&page(url)?)
    } else if let Some(album) = regex!(r"(?i)^https?://(?:www\.|m\.)?imgur\.com/(?:a|gallery|t/[^/]+)/(?:[^/?#]*-)?([A-Za-z0-9]+)").captures(url) {
        let api = format!("https://api.imgur.com/post/v1/albums/{}?client_id={IMGUR_CLIENT}&include=media", &album[1]);
        imgur(&page(&api)?)
    } else if let Some(post) = regex!(r"(?i)^https?://(?:www\.)?bsky\.app/profile/([^/?#]+)/post/([A-Za-z0-9]+)").captures(url) {
        let api = "https://public.api.bsky.app/xrpc/app.bsky.feed.getPostThread";
        let address = format!("at://{}/app.bsky.feed.post/{}", &post[1], &post[2]);
        bluesky(&page(&format!("{api}?uri={address}&depth=0&parentHeight=0"))?)
    } else {
        None
    };
    post.filter(|post| !post.media.is_empty())
}

fn page(url: &str) -> Option<String> {
    let response = http::get_page(url).ok().filter(|r| r.is_success())?;
    let bytes = response.read_up_to(MAX_PAGE_BYTES).ok()?;
    Some(String::from_utf8_lossy(&bytes).into_owned())
}

/// Reads the JSON value that follows `"key":` somewhere in a page.
fn value_after<T: DeserializeOwned>(page: &str, key: &str) -> Option<T> {
    let start = page.find(&format!("\"{key}\":"))? + key.len() + 3;
    let mut values = serde_json::Deserializer::from_str(&page[start..]).into_iter::<T>();
    values.next()?.ok()
}

pub fn tiktok(page: &str) -> Option<Post> {
    #[derive(Deserialize)]
    #[serde(rename_all = "camelCase")]
    struct ImagePost {
        images: Vec<Image>,
    }
    #[derive(Deserialize)]
    #[serde(rename_all = "camelCase")]
    struct Image {
        #[serde(rename = "imageURL")]
        address: Address,
        #[serde(default)]
        image_width: i32,
        #[serde(default)]
        image_height: i32,
    }
    #[derive(Deserialize)]
    #[serde(rename_all = "camelCase")]
    struct Address {
        url_list: Vec<String>,
    }
    #[derive(Deserialize, Default)]
    #[serde(rename_all = "camelCase", default)]
    struct Music {
        play_url: String,
    }

    // The post comes first in the page. Everything after it belongs to it or to the site.
    let post = page.find("\"itemStruct\":").map_or(page, |start| &page[start..]);
    let images: ImagePost = value_after(post, "imagePost")?;
    let mut media: Vec<Media> = images
        .images
        .into_iter()
        .filter_map(|image| {
            let url = image.address.url_list.into_iter().find(|u| links::is_http(u))?;
            Some(Media {
                thumbnail_url: url.clone(),
                url,
                category: Category::Image,
                width: image.image_width,
                height: image.image_height,
                bytes: 0,
            })
        })
        .collect();
    let music: Music = value_after(post, "music").unwrap_or_default();
    if !media.is_empty() && links::is_http(&music.play_url) {
        media.push(Media {
            url: music.play_url,
            thumbnail_url: String::new(),
            category: Category::Music,
            width: 0,
            height: 0,
            bytes: 0,
        });
    }
    Some(Post { title: value_after(post, "desc").unwrap_or_default(), media })
}

pub fn imgur(json: &str) -> Option<Post> {
    #[derive(Deserialize)]
    struct Album {
        #[serde(default)]
        title: Option<String>,
        media: Vec<Item>,
    }
    #[derive(Deserialize)]
    struct Item {
        id: String,
        #[serde(default)]
        mime_type: String,
        url: String,
        #[serde(default)]
        width: i32,
        #[serde(default)]
        height: i32,
        #[serde(default)]
        size: i64,
    }
    let album: Album = serde_json::from_str(json).ok()?;
    let media = album
        .media
        .into_iter()
        .filter(|item| links::is_http(&item.url))
        .map(|item| Media {
            // Imgur makes a 640-pixel copy of every upload, named with an "l"
            thumbnail_url: format!("https://i.imgur.com/{}l.jpg", item.id),
            category: if item.mime_type.starts_with("video/") { Category::Video } else { Category::Image },
            url: item.url,
            width: item.width,
            height: item.height,
            bytes: item.size,
        })
        .collect();
    Some(Post { title: album.title.unwrap_or_default(), media })
}

pub fn bluesky(json: &str) -> Option<Post> {
    #[derive(Deserialize)]
    struct Answer {
        thread: Thread,
    }
    #[derive(Deserialize)]
    struct Thread {
        post: Entry,
    }
    #[derive(Deserialize)]
    struct Entry {
        #[serde(default)]
        record: Record,
        #[serde(default)]
        embed: Option<Embed>,
    }
    #[derive(Deserialize, Default)]
    #[serde(default)]
    struct Record {
        text: String,
    }
    /// Up to four photos come as `images`, more as `items`. A post that quotes another has its own under `media`.
    #[derive(Deserialize, Default)]
    #[serde(default)]
    struct Embed {
        images: Vec<Image>,
        items: Vec<Image>,
        media: Option<Box<Embed>>,
    }
    #[derive(Deserialize, Default)]
    #[serde(default)]
    struct Image {
        #[serde(alias = "thumbnail")]
        thumb: String,
        fullsize: String,
    }

    let post = serde_json::from_str::<Answer>(json).ok()?.thread.post;
    let embed = post.embed?;
    let embed = match embed.media {
        Some(own) => *own,
        None => embed,
    };
    let media = embed
        .images
        .into_iter()
        .chain(embed.items)
        .filter(|image| links::is_http(&image.fullsize))
        .map(|image| Media {
            url: image.fullsize,
            thumbnail_url: image.thumb,
            category: Category::Image,
            // Bluesky only tells the size of what was uploaded, not of what it serves
            width: 0,
            height: 0,
            bytes: 0,
        })
        .collect();
    Some(Post { title: post.record.text, media })
}
