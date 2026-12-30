use grabbit_core::engine::{drop_half_converted, friendly_error};
use grabbit_core::extractor::{is_finishing, parse_progress};
use grabbit_core::http::full_size;
use grabbit_core::info::{plain_streams, to_analysis, Info};
use grabbit_core::links::*;
use grabbit_core::models::*;
use grabbit_core::{analyzer, posts, scraper};

fn transfer(extra: &str) -> Transfer {
    let json = format!(r#"{{"id":"t1","title":"Song","sourceUrl":"https://example.com/a.mp3","category":"MUSIC"{extra}}}"#);
    serde_json::from_str(&json).unwrap()
}

#[test]
fn status_text_covers_every_state() {
    for (extra, expected) in [
        (r#","statusPhase":"Preparing link...""#, "Preparing link..."),
        (r#","progressPercent":5"#, "Starting (5%)"),
        (r#","progressPercent":30"#, "Grabbing (30%)"),
        (r#","progressPercent":55"#, "Halfway done (55%)"),
        (r#","progressPercent":92"#, "Almost ready (92%)"),
        (r#","progressPercent":70,"statusPhase":"Finishing up""#, "Almost ready (70%)"),
        (r#","progressPercent":55,"status":"PAUSED""#, "Paused (55%)"),
        (r#","status":"PAUSED","waitingForWifi":true"#, "Waiting for Wi-Fi"),
        (r#","status":"FAILED","errorMessage":"Video unavailable or removed""#, "Video unavailable or removed"),
        (r#","status":"FAILED""#, "Could not save — tap Resume to retry"),
        (r#","progressPercent":40,"qualityLabel":"720p","speedBytesPerSec":4194304"#, "720p • Grabbing (40%) • 4.0 MB/s"),
        (r#","downloadedBytes":3145728"#, "Grabbing • 3.0 MB"),
    ] {
        assert_eq!(transfer(extra).status_text(), expected, "{extra}");
    }
}

#[test]
fn links_are_found_and_checked() {
    let found = |text| extract_url(text);
    assert_eq!(found("Check this out: https://example.com/video.mp4!").as_deref(), Some("https://example.com/video.mp4"));
    assert_eq!(found("  https://youtube.com/watch?v=jNQXAC9IVRw.  ").as_deref(), Some("https://youtube.com/watch?v=jNQXAC9IVRw"));
    assert_eq!(found("Just plain text without any link"), None);
    for good in ["https://www.youtube.com/watch?v=a", "youtu.be/jNQXAC9IVRw", "https://x.com/user/status/999", "https://例え.jp/ü"] {
        assert!(is_valid(good), "{good}");
    }
    for bad in ["not a url", "hello", "   ", "", "https://"] {
        assert!(!is_valid(bad), "{bad}");
    }
}

#[test]
fn platforms_are_recognised() {
    for (url, name) in [
        ("https://www.youtube.com/shorts/abc", "YouTube"),
        ("https://youtu.be/jNQXAC9IVRw", "YouTube"),
        ("https://vm.tiktok.com/ZM123/", "TikTok"),
        ("https://www.instagram.com/reel/xyz/", "Instagram"),
        ("https://instagr.am/p/abc123/", "Instagram"),
        ("https://fb.watch/1234/", "Facebook"),
        ("https://x.com/user/status/123", "X"),
        ("https://netflix.com/title/1", "Web"),
        ("https://www.reddit.com/r/videos/comments/1/", "Reddit"),
        ("https://soundcloud.com/artist/track", "SoundCloud"),
        ("https://www.pinterest.co.uk/pin/123456/", "Pinterest"),
        ("https://www.threads.net/@user/post/123", "Threads"),
        ("https://cdn.example.com/clip.mp4", "Web"),
    ] {
        assert_eq!(platform(url), name, "{url}");
    }
    assert!(is_short_or_share("https://pin.it/12345"));
    assert!(is_short_or_share("https://www.facebook.com/share/r/abc123/"));
    assert!(!is_short_or_share("https://www.youtube.com/watch?v=jNQXAC9IVRw"));
}

#[test]
fn the_right_downloader_is_chosen() {
    assert!(needs_extractor("https://www.youtube.com/watch?v=a", Category::Video));
    assert!(needs_extractor("https://cdn.example.com/stream.m3u8", Category::Video));
    assert!(needs_extractor("https://cdn.example.com/clip.mp4", Category::Music));
    assert!(!needs_extractor("https://cdn.example.com/clip.mp4", Category::Video));
    assert!(!needs_extractor("https://cdn.example.com/song.mp3", Category::Music));
}

#[test]
fn format_selectors_respect_the_choice() {
    assert!(video_selector(Some(1080), None, true).contains("height<=1080"));
    let small = video_selector(Some(384), None, true);
    assert!(small.contains("width<=384") && small.ends_with("/bv*+ba/b"));
    assert!(video_selector(Some(720), Some("22"), true).starts_with("22/"));
    assert!(video_selector(Some(720), Some("137"), false).starts_with("137+ba[acodec^=mp4a]/"));
    assert_eq!(audio_selector(AudioFormat::Mp3High), "ba/b");
    assert!(audio_selector(AudioFormat::M4aOriginal).contains("ext=m4a"));
}

#[test]
fn names_are_safe_and_readable() {
    assert_eq!(sanitize_file_name("Me at the zoo: 2026? / * | \"<>.", "x"), "Me at the zoo 2026");
    assert_eq!(sanitize_file_name("   ///...   ", "Saved Media"), "Saved Media");
    assert!(sanitize_file_name(&"😀".repeat(80), "x").len() <= 200);
    assert_eq!(friendly_title("https://example.com/media/family_trip_2026.mp4", "", None), "Family Trip 2026");
    assert_eq!(friendly_title("https://www.youtube.com/watch", "", None), "YouTube Media");
    let header = "attachment; filename*=UTF-8''my%20caf%C3%A9.mp4";
    assert_eq!(disposition_filename(header).as_deref(), Some("my café.mp4"));
    assert_eq!(format_bytes(25_794_970), "24.6 MB");
}

#[test]
fn the_type_comes_from_the_file_not_from_words() {
    assert_eq!(infer_category("https://example.com/song.mp3", ""), Category::Music);
    assert_eq!(infer_category("https://soundcloud.com/artist/track", ""), Category::Music);
    assert_eq!(infer_category("https://example.com/my-piano-song", ""), Category::Video);
    assert_eq!(infer_category("https://example.com/photo.png", ""), Category::Image);
}

#[test]
fn youtube_pictures_come_from_the_id() {
    for (url, id) in [
        ("https://www.youtube.com/watch?v=jNQXAC9IVRw", Some("jNQXAC9IVRw")),
        ("https://youtu.be/jNQXAC9IVRw?t=5", Some("jNQXAC9IVRw")),
        ("https://www.youtube.com/shorts/abc123_XYZ", Some("abc123_XYZ")),
        ("https://music.youtube.com/watch?v=jNQXAC9IVRw", Some("jNQXAC9IVRw")),
        ("https://example.com/video.mp4", None),
    ] {
        assert_eq!(youtube_id(url).as_deref(), id, "{url}");
    }
    assert_eq!(quick_thumbnail("https://youtu.be/jNQXAC9IVRw"), "https://i.ytimg.com/vi/jNQXAC9IVRw/mqdefault.jpg");
    assert_eq!(quick_thumbnail("https://example.com/video.mp4"), "");
}

#[test]
fn state_files_of_older_versions_still_open() {
    let raw = r#"{"settings":{"wifiOnly":false,"videoQuality":"SMALLER_FILE","unknown":1},
        "savedItems":[{"id":"old1","title":"Old Clip","category":"VIDEO","sizeLabel":"1.0 MB","sizeBytes":1048576,
        "formatLabel":"MP4","dateLabel":"Dec 20","savedTimestampMs":1,"sourceUrl":"https://youtu.be/a","localFilePath":"/tmp/old.mp4",
        "durationSeconds":10}],
        "activeTransfers":[{"id":"t","title":"S","sourceUrl":"u","category":"MUSIC","status":"PAUSED","waitingForWifi":true,
        "audioFormat":"M4A_ORIGINAL","maxShortSide":null,"formatId":null,"statusPhase":null,"errorMessage":null}]}"#;
    let state: AppState = serde_json::from_str(raw).unwrap();
    assert!(!state.settings.wifi_only && state.settings.auto_paste_links);
    assert_eq!(state.settings.video_quality, VideoQuality::SmallerFile);
    assert_eq!(state.settings.theme, None);
    let chosen: Settings = serde_json::from_str(r#"{"darkMode":true,"theme":"DUSK"}"#).unwrap();
    assert_eq!(serde_json::to_value(&chosen).unwrap()["theme"], "DUSK");
    assert_eq!(state.saved_items[0].thumbnail_url, "");
    assert!(state.active_transfers[0].waiting_for_wifi && state.active_transfers[0].has_audio_track);
    assert_eq!(state.active_transfers[0].audio_format, AudioFormat::M4aOriginal);
    let again: AppState = serde_json::from_str(&serde_json::to_string(&state).unwrap()).unwrap();
    assert_eq!(serde_json::to_value(again).unwrap(), serde_json::to_value(&state).unwrap());
}

const INFO: &str = r#"{"title":" Zoo ","duration":19.4,"extractor_key":"Youtube","thumbnails":[
    {"url":"https://i.example/small.jpg","width":120,"height":90},{"url":"https://i.example/big.jpg","width":1280,"height":720}],
  "formats":[
    {"format_id":"sb0","ext":"mhtml","vcodec":"none","acodec":"none","protocol":"mhtml","url":"https://a/sb"},
    {"format_id":"139","ext":"m4a","vcodec":"none","acodec":"mp4a.40.5","filesize":100,"protocol":"https","url":"https://a/139"},
    {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","filesize":300,"protocol":"https","url":"https://a/140"},
    {"format_id":"251","ext":"webm","vcodec":"none","acodec":"opus","filesize":400,"protocol":"https","url":"https://a/251"},
    {"format_id":"18","ext":"mp4","vcodec":"avc1","acodec":"mp4a","width":640,"height":360,"filesize":900,"tbr":300.5,"protocol":"https","url":"https://a/18"},
    {"format_id":"248","ext":"webm","vcodec":"vp9","acodec":"none","width":1920,"height":1080,"filesize":5000,"tbr":900,"protocol":"https","url":"https://a/248"},
    {"format_id":"137","ext":"mp4","vcodec":"avc1.6","acodec":"none","width":1920,"height":1080,"filesize":"6000","tbr":null,"protocol":"https","url":"https://a/137"},
    {"format_id":"299","ext":"mp4","vcodec":"avc1.6","acodec":"none","width":2560,"height":1440,"filesize_approx":7000.7,"protocol":"m3u8_native","url":"https://a/299"}]}"#;

#[test]
fn choices_are_the_ones_the_site_has() {
    let info = Info::parse(INFO).unwrap();
    let found = to_analysis("https://youtu.be/jNQXAC9IVRw", "https://youtu.be/jNQXAC9IVRw", &info, "/i.json").with_defaults(VideoQuality::ClearHd);
    assert_eq!((found.title.as_str(), found.duration_seconds, found.platform.as_str()), ("Zoo", 19, "YouTube"));
    assert_eq!(found.thumbnail_url, "https://i.example/big.jpg");
    let videos: Vec<_> = found.video_options.iter().map(|o| (o.id.as_str(), o.label.as_str(), o.format_id.as_deref().unwrap(), o.estimated_size_bytes)).collect();
    assert_eq!(videos, [("video_1440", "1440p", "299", 7300), ("video_1080", "1080p", "137", 6300), ("video_384", "360p", "18", 900)]);
    assert_eq!(found.audio_options.iter().map(|o| o.estimated_size_bytes).collect::<Vec<_>>(), [300, 0, 0]);
    assert_eq!(found.default_category, Some(Category::Video));
    assert_eq!(found.default_video_option, "video_1080");
    assert_eq!(found.default_audio_option, "audio_mp3_high");
    assert_eq!(found.with_defaults(VideoQuality::SmallerFile).default_video_option, "video_384");
}

#[test]
fn an_ordinary_web_page_is_not_shown_under_an_internal_name() {
    let platform = |key: &str| {
        let info = Info::parse(&INFO.replace("Youtube", key)).unwrap();
        to_analysis("https://example.org/a", "https://example.org/a", &info, "/i.json").platform
    };
    assert_eq!(["Generic", "HTML5MediaEmbed", " ", "Bandcamp"].map(platform), ["Web", "Web", "Web", "Bandcamp"]);
}

#[test]
fn streams_match_what_the_extractor_would_take() {
    let info = Info::parse(INFO).unwrap();
    let ids = |category, audio, id, has_audio| {
        plain_streams(&info, category, audio, id, has_audio).map(|s| s.iter().map(|s| s.format_id.clone()).collect::<Vec<_>>().join("+"))
    };
    assert_eq!(ids(Category::Video, AudioFormat::Mp3High, Some("137"), false).as_deref(), Some("137+140"));
    assert_eq!(ids(Category::Video, AudioFormat::Mp3High, Some("18"), true).as_deref(), Some("18"));
    assert_eq!(ids(Category::Music, AudioFormat::M4aOriginal, None, true).as_deref(), Some("140"));
    assert_eq!(ids(Category::Music, AudioFormat::Mp3High, None, true).as_deref(), Some("251"));
    assert_eq!(ids(Category::Video, AudioFormat::Mp3High, Some("299"), false), None, "stream lists are left to the extractor");
}

#[test]
fn odd_descriptions_do_not_break_the_lookup() {
    let single = Info::parse(r#"{"title":"A","url":"https://a/x.mp4","ext":"mp4"}"#).unwrap();
    let found = to_analysis("https://a.com/p", "https://a.com/p", &single, "");
    assert_eq!(found.video_options.len(), 0, "nothing says that this is a video");
    let list = Info::parse(r#"{"title":"List","entries":[null,{"title":"One","formats":[{"format_id":"0","url":"https://a/v","ext":"mp4","vcodec":"h264","acodec":null}]}]}"#).unwrap();
    let found = to_analysis("https://a.com/p", "https://a.com/p", &list, "");
    assert_eq!((found.title.as_str(), found.video_options[0].id.as_str()), ("One", "video_source"));
    assert_eq!(found.audio_options.len(), 3);
    assert!(Info::parse("WARNING").is_none());
}

#[test]
fn nothing_can_be_chosen_before_the_lookup_finishes() {
    let instant = analyzer::instant("https://www.youtube.com/watch?v=abc");
    assert!(instant.is_inspecting && !instant.has_options());
}

#[test]
fn the_picker_opens_on_a_type_that_exists() {
    let option = |id: &str, category| QualityOption::new(id, id, category);
    let images = Analysis { image_options: vec![option("img", Category::Image)], ..Analysis::default() };
    let images = images.with_defaults(VideoQuality::ClearHd);
    assert_eq!(images.default_category, Some(Category::Image));
    assert_eq!((images.default_image_option.as_str(), images.default_video_option.as_str()), ("img", ""));
    let both = Analysis { video_options: vec![option("v", Category::Video)], ..images }.with_defaults(VideoQuality::ClearHd);
    assert_eq!(both.default_category, Some(Category::Video));
}

#[test]
fn pages_give_up_their_media() {
    let html = r#"<html><head><meta property="og:title" content="Cozy Desk Setup" />
        <meta property="og:image" content="https://i.pinimg.com/originals/aa/bb/cc.jpg" /></head><body>
        <script>{"url":"https:\/\/v1.pinimg.com\/videos\/mc\/720p\/ab\/cd\/ef.mp4"}</script></body></html>"#;
    let pin = scraper::extract_from_html("https://www.pinterest.com/pin/123/", html).unwrap();
    assert_eq!(pin.media_url, "https://v1.pinimg.com/videos/mc/720p/ab/cd/ef.mp4");
    assert_eq!(pin.title.as_deref(), Some("Cozy Desk Setup"));
    assert_eq!(pin.thumbnail_url.as_deref(), Some("https://i.pinimg.com/originals/aa/bb/cc.jpg"));
    assert_eq!(pin.images[0].url, "https://i.pinimg.com/originals/aa/bb/cc.jpg");

    let html = r#"<head><meta content="https://cdn.site.org/thumb.jpg" property="og:image" />
        <meta content="https://cdn.site.org/clip.mp4?token=1&amp;exp=2" property="og:video" /><title>Awesome &amp; Clip</title></head>"#;
    let og = scraper::extract_from_html("https://site.org/watch/1", html).unwrap();
    assert_eq!(og.media_url, "https://cdn.site.org/clip.mp4?token=1&exp=2");
    assert_eq!(og.title.as_deref(), Some("Awesome & Clip"));

    let html = r#"<video controls><source src="/media/demo.m3u8" type="application/x-mpegURL"></video>"#;
    let video = scraper::extract_from_html("https://example.org/post/42", html).unwrap();
    assert!(video.is_manifest && video.media_url == "https://example.org/media/demo.m3u8");

    let html = r#"<img srcset="a-300.jpg 300w, /b/a-900.jpg 900w" src="a.jpg"><img src="x.png" width="16"><img src='data:image/png;base64,AA'>"#;
    let images = scraper::extract_from_html("https://example.org/post/42", html).unwrap();
    assert_eq!(images.images.iter().map(|i| i.url.as_str()).collect::<Vec<_>>(), ["https://example.org/b/a-900.jpg"]);
    assert!(scraper::extract_from_html("https://example.org/", "<p>Hello</p>").is_none());

    // A crowded page gives its first pictures, each in the best size it is mentioned in
    let pins: String = (0..500)
        .map(|n| format!(r#"<img src="https://i.pinimg.com/236x/a/{n}.jpg"> "https://i.pinimg.com/736x/a/{n}.jpg" "#))
        .collect();
    let best = r#""https://i.pinimg.com/originals/a/499.jpg""#;
    let crowded = scraper::extract_from_html("https://www.pinterest.com/", &(pins + best)).unwrap().images;
    let urls: Vec<&str> = crowded.iter().map(|i| i.url.as_str()).collect();
    assert_eq!((urls.len(), urls[0]), (20, "https://i.pinimg.com/originals/a/499.jpg"));
    assert_eq!((urls[1], urls[19]), ("https://i.pinimg.com/736x/a/0.jpg", "https://i.pinimg.com/736x/a/18.jpg"));
}

#[test]
fn page_furniture_is_dropped() {
    assert!(!scraper::is_page_furniture("https://images.pixels.com/silicon-valley.jpg"));
    assert!(scraper::is_page_furniture("https://example.com/assets/site-logo.png"));
    assert!(scraper::is_page_furniture("https://pbs.twimg.com/profile_images/1/a.jpg"));
}

#[test]
fn rendered_pages_are_read() {
    let raw = r#"{"t":"A post","i":[{"u":"https://a.com/1.jpg","w":800,"h":600},{"u":"https://a.com/avatar.jpg","w":300,"h":300}]}"#;
    let page = scraper::parse_rendered(raw).unwrap();
    assert_eq!((page.title.as_deref(), page.images.len()), (Some("A post"), 1));
    assert!(scraper::parse_rendered("null").is_none());
    let raw = r#"{"t":"","i":[{"u":"https://a.fbcdn.net/v/1/p_n.jpg?s=640","w":640,"h":640},{"u":"https://a.fbcdn.net/v/1/p_n.jpg?s=1080","w":1080,"h":1080}]}"#;
    let images = scraper::parse_rendered(raw).unwrap().images;
    assert_eq!(images.iter().map(|i| i.width).collect::<Vec<_>>(), [1080]);
}

#[test]
fn posts_open_their_embed_page() {
    let page = scraper::page_to_render;
    assert_eq!(page("https://x.com/B/status/266031293945503744?s=20"), "https://platform.twitter.com/embed/Tweet.html?id=266031293945503744");
    assert_eq!(page("https://www.instagram.com/p/CUbHfhpswxt/?igsh=abc"), "https://www.instagram.com/p/CUbHfhpswxt/embed/captioned/");
    assert_eq!(page("https://imgur.com/a/x"), "https://imgur.com/a/x");
    let full = scraper::full_size_variant;
    assert_eq!(full("https://pbs.twimg.com/media/AB?format=jpg&name=small").as_deref(), Some("https://pbs.twimg.com/media/AB?format=jpg&name=orig"));
    assert_eq!(full("https://example.com/a.jpg?name=small"), None);
}

#[test]
fn extractor_output_is_understood() {
    assert_eq!(parse_progress("[download]  42.1% of 10.00MiB at 4.00MiB/s ETA 00:01"), (Some(42), Some(4_194_304)));
    assert_eq!(parse_progress("[download] 100% of 1MiB at 500KiB/s ETA 00:09"), (Some(100), Some(512_000)));
    assert_eq!(parse_progress("[Merger] Merging formats into output.mp4"), (None, None));
    assert!(is_finishing("[Merger] Merging formats") && is_finishing("[FixupM4a] x") && !is_finishing("[download] 1%"));
    assert_eq!(friendly_error("ERROR: Sign in to confirm"), "Private or login-required link");
    assert_eq!(friendly_error("HTTP Error 404"), "Video unavailable or removed");
    assert_eq!(friendly_error("network connection: dns"), "Network error — tap Resume");
    assert_eq!(friendly_error("response body closed before all bytes were read"), "Network error — tap Resume");
}

#[test]
fn sizes_are_only_shown_when_the_server_gives_them() {
    assert_eq!(full_size(206, Some("bytes 0-0/1234"), Some("1")), 1234);
    assert_eq!(full_size(206, Some("bytes 0-0/*"), Some("1")), 0);
    assert_eq!(full_size(206, None, Some("1")), 0);
    assert_eq!(full_size(200, None, Some("99")), 99);
}

#[test]
fn a_half_converted_song_is_made_again() {
    let stage = std::env::temp_dir().join(format!("grabbit-half-{}", std::process::id()));
    std::fs::create_dir_all(&stage).unwrap();
    let (source, song) = (stage.join("media.webm"), stage.join("media.mp3"));
    std::fs::write(&source, "original").unwrap();
    std::fs::write(&song, "half").unwrap();
    drop_half_converted(&stage, "mp3");
    assert!(source.exists() && !song.exists());

    // Without anything to make it from, the file is the download itself
    std::fs::remove_file(&source).unwrap();
    std::fs::write(&song, "whole").unwrap();
    drop_half_converted(&stage, "mp3");
    assert!(song.exists());
    std::fs::remove_dir_all(&stage).unwrap();
}

#[test]
fn every_link_in_a_text_is_found() {
    let text = "Two: https://youtu.be/jNQXAC9IVRw, and\nhttps://x.com/a/status/1 (https://youtu.be/jNQXAC9IVRw)";
    assert_eq!(extract_urls(text), ["https://youtu.be/jNQXAC9IVRw", "https://x.com/a/status/1"]);
    let joined = "https://www.instagram.com/p/AB/https://vm.tiktok.com/ZM1https://www.instagram.com/p/C?igsh=Mz==https://vm.tiktok.com/ZM2/";
    assert_eq!(
        extract_urls(joined),
        ["https://www.instagram.com/p/AB/", "https://vm.tiktok.com/ZM1", "https://www.instagram.com/p/C?igsh=Mz==", "https://vm.tiktok.com/ZM2/"]
    );
    let archived = "https://web.archive.org/web/2020/https://example.com/a.mp4 https://a.com/?u=https://b.com/c";
    assert_eq!(extract_urls(archived), ["https://web.archive.org/web/2020/https://example.com/a.mp4", "https://a.com/?u=https://b.com/c"]);
    assert!(extract_urls("no links, https:// neither").is_empty());
    let lite = "https://vm.tiktok.com/ZM1/ This post is shared via TikTok Lite. Download TikTok Lite to enjoy more posts: https://www.tiktok.com/tiktoklite";
    assert_eq!(extract_urls(lite), ["https://vm.tiktok.com/ZM1/"]);
}

#[test]
fn photo_posts_are_read() {
    let page = r#"<script id="api-data">{"itemStruct":{"id":"7","desc":"Matchday #1","imagePost":{"images":[
        {"imageURL":{"urlList":["https:\u002F\u002Fp16.tiktokcdn.com\u002Fa.jpeg?x=1","https://p19.tiktokcdn.com/a.jpeg"]},"imageWidth":1080,"imageHeight":1920},
        {"imageURL":{"urlList":["https://p16.tiktokcdn.com/b.jpeg"]},"imageWidth":1080,"imageHeight":1440}],"title":"T"},
        "music":{"id":"1","playUrl":"https://v58.tiktokcdn.com/s/?mime_type=audio_mpeg"}}}</script>"#;
    let post = posts::tiktok(page).unwrap();
    assert_eq!(post.title, "Matchday #1");
    let media: Vec<_> = post.media.iter().map(|m| (m.url.as_str(), m.category, m.height)).collect();
    assert_eq!(media, [
        ("https://p16.tiktokcdn.com/a.jpeg?x=1", Category::Image, 1920),
        ("https://p16.tiktokcdn.com/b.jpeg", Category::Image, 1440),
        ("https://v58.tiktokcdn.com/s/?mime_type=audio_mpeg", Category::Music, 0),
    ]);
    assert!(posts::tiktok("<html></html>").is_none());

    let album = r#"{"title":"138","media":[{"id":"693j2Kr","mime_type":"image/jpeg","url":"https://i.imgur.com/693j2Kr.jpeg","width":951,"height":1400,"size":316390},
        {"id":"V1","mime_type":"video/mp4","url":"https://i.imgur.com/V1.mp4"}]}"#;
    let post = posts::imgur(album).unwrap();
    assert_eq!((post.media[0].thumbnail_url.as_str(), post.media[0].bytes), ("https://i.imgur.com/693j2Krl.jpg", 316_390));
    assert_eq!(post.media[1].category, Category::Video);

    let few = r#"{"thread":{"post":{"record":{"text":"Hi"},"embed":{"$type":"app.bsky.embed.images#view","images":[{"thumb":"https://c/t1","fullsize":"https://c/f1"}]}}}}"#;
    let many = r#"{"thread":{"post":{"record":{"text":"Hi"},"embed":{"items":[{"thumbnail":"https://c/t1","fullsize":"https://c/f1"},{"thumbnail":"https://c/t2","fullsize":"https://c/f2"}]}}}}"#;
    let quote = r#"{"thread":{"post":{"record":{"text":"Hi"},"embed":{"record":{},"media":{"images":[{"thumb":"https://c/t1","fullsize":"https://c/f1"}]}}}}}"#;
    let count = |json| posts::bluesky(json).unwrap().media.iter().map(|m| m.thumbnail_url.clone()).collect::<Vec<_>>();
    assert_eq!((count(few), count(many), count(quote)), (vec!["https://c/t1".into()], vec!["https://c/t1".into(), "https://c/t2".into()], vec!["https://c/t1".to_string()]));
}

#[test]
fn a_cover_never_stands_in_for_a_post() {
    for post in [
        "https://www.instagram.com/p/BQ0eAlwhDrw/",
        "https://instagram.com/someone/reel/abc/?igsh=1",
        "https://www.tiktok.com/@a.b/photo/7557376330036153622",
        "https://bsky.app/profile/bsky.app/post/3mnslrkd6ok2g",
        "https://m.youtube.com/watch?v=aqz-KE-bpKQ",
        "https://youtu.be/aqz-KE-bpKQ",
    ] {
        assert!(is_known_post(post), "{post}");
    }
    for other in ["https://www.instagram.com/someone/", "https://www.pinterest.com/pin/1/", "https://example.com/p/youtube.com/watch"] {
        assert!(!is_known_post(other), "{other}");
    }
    let bot = "ERROR: Sign in to confirm you\u{2019}re not a bot. Use --cookies-from-browser";
    assert!(analyzer::why_failed(bot).contains("later") && friendly_error(bot).contains("later"));
    let messages = ["login required", "ERROR: No video formats found!", "The read operation timed out"].map(analyzer::why_failed);
    assert!(messages[0].contains("private") && messages[1] == analyzer::NO_MEDIA && messages[2].contains("try again"));
}

#[test]
fn removed_videos_are_not_offered() {
    let list = r#"{"_type":"playlist","title":"L","entries":[
        {"_type":"url","url":"https://www.youtube.com/watch?v=GvgqDSnpRQM","title":"Epic Storms","duration":121},
        {"_type":"url","url":"https://www.youtube.com/watch?v=fIc_VEQ7Vo0","title":null,"duration":null},
        {"_type":"url","url":"https://www.youtube.com/watch?v=07718Vcwcyc","title":"[Private video]"},
        {"_type":"url","url":"https://www.youtube.com/watch?v=aaaaaaaaaaa","title":"Live now"},
        {"_type":"url","url":"https://soundcloud.com/a/b"}]}"#;
    let list = Info::parse(list).unwrap();
    let gone: Vec<bool> = list.parts().iter().map(|(_, entry)| entry.is_gone()).collect();
    assert_eq!(gone, [false, true, true, false, false]);
}
