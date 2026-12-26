//! The bridge to the app. Function names follow `com.grabbit.downloader.core.Core`.

use crate::engine::{Engine, Host, MediaInfo};
use crate::extractor::Extractor;
use crate::models::{Category, Choice, Settings};
use crate::statuses::Entry;
use crate::updates::Updater;
use crate::{analyzer, http, links, scraper};
use jni::objects::{GlobalRef, JByteArray, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jbyteArray, jint, jstring};
use jni::{JNIEnv, JavaVM};
use std::fs::File;
use std::os::fd::FromRawFd;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::{Path, PathBuf};
use std::ptr::null_mut;
use std::sync::{Arc, OnceLock};

const MAX_THUMBNAIL_BYTES: usize = 8 << 20;

static ENGINE: OnceLock<Arc<Engine>> = OnceLock::new();
static UPDATER: OnceLock<Updater> = OnceLock::new();

struct AndroidHost {
    vm: JavaVM,
    host: GlobalRef,
}

enum Arg<'a> {
    Text(&'a str),
    Flag(bool),
}

impl AndroidHost {
    /// Calls a method of `CoreHost`. A Java exception counts as "nothing returned".
    fn call<T>(&self, name: &str, returns: &str, args: &[Arg], read: impl FnOnce(&mut JNIEnv, jni::objects::JValueOwned) -> Option<T>) -> Option<T> {
        let mut env = self.vm.attach_current_thread_permanently().ok()?;
        let result = env.with_local_frame(16, |env| -> jni::errors::Result<Option<T>> {
            let mut signature = String::from("(");
            let mut texts: Vec<JObject> = Vec::new();
            for arg in args {
                match arg {
                    Arg::Text(text) => {
                        signature.push_str("Ljava/lang/String;");
                        texts.push(env.new_string(text)?.into());
                    }
                    Arg::Flag(_) => signature.push('Z'),
                }
            }
            signature.push(')');
            signature.push_str(returns);
            let mut texts = texts.iter();
            let values: Vec<JValue> = args
                .iter()
                .map(|arg| match arg {
                    Arg::Text(_) => JValue::Object(texts.next().expect("one object per text")),
                    Arg::Flag(flag) => JValue::Bool(*flag as jboolean),
                })
                .collect();
            let value = env.call_method(&self.host, name, signature, &values)?;
            Ok(read(env, value))
        });
        if env.exception_check().unwrap_or(false) {
            let _ = env.exception_clear();
            return None;
        }
        result.ok().flatten()
    }

    fn run(&self, name: &str, args: &[Arg]) {
        self.call(name, "V", args, |_, _| Some(()));
    }

    fn flag(&self, name: &str) -> bool {
        self.call(name, "Z", &[], |_, value| value.z().ok()).unwrap_or(true)
    }

    fn text(&self, name: &str, args: &[Arg]) -> Option<String> {
        self.call(name, "Ljava/lang/String;", args, |env, value| {
            let text = JString::from(value.l().ok()?);
            if text.is_null() {
                return None;
            }
            env.get_string(&text).ok().map(String::from)
        })
    }
}

fn category_name(category: Category) -> &'static str {
    match category {
        Category::Video => "VIDEO",
        Category::Music => "MUSIC",
        Category::Image => "IMAGE",
    }
}

fn category_from(name: &str) -> Category {
    match name {
        "MUSIC" => Category::Music,
        "IMAGE" => Category::Image,
        _ => Category::Video,
    }
}

impl Host for AndroidHost {
    fn show(&self, state_json: &str, full: bool) {
        self.run("show", &[Arg::Text(state_json), Arg::Flag(full)]);
    }

    fn is_online(&self) -> bool {
        self.flag("isOnline")
    }

    fn is_unmetered(&self) -> bool {
        self.flag("isUnmetered")
    }

    fn render_page(&self, url: &str) -> Option<String> {
        self.text("renderPage", &[Arg::Text(url)])
    }

    fn inspect(&self, path: &Path) -> MediaInfo {
        let ext = path.extension().map(|e| e.to_string_lossy().into_owned()).unwrap_or_default();
        let image = || match imagesize::size(path) {
            Ok(size) if size.width > 0 && size.height > 0 => format!("{}×{}", size.width, size.height),
            _ => String::new(),
        };
        if links::is_image_ext(&ext) {
            return MediaInfo { resolution: image(), ..MediaInfo::default() };
        }
        self.text("inspect", &[Arg::Text(&path.to_string_lossy())])
            .and_then(|raw| serde_json::from_str(&raw).ok())
            .unwrap_or_else(|| MediaInfo { resolution: image(), ..MediaInfo::default() })
    }

    fn cache_thumbnail(&self, id: &str, url: &str, fallback_url: &str) -> Option<String> {
        self.text("cacheThumbnail", &[Arg::Text(id), Arg::Text(url), Arg::Text(fallback_url)])
    }

    fn thumbnail_for_file(&self, id: &str, path: &Path, url: &str, source_url: &str) -> Option<String> {
        self.text("thumbnailForFile", &[Arg::Text(id), Arg::Text(&path.to_string_lossy()), Arg::Text(url), Arg::Text(source_url)])
    }

    fn remove_thumbnail(&self, id: &str, path: &str) {
        self.run("removeThumbnail", &[Arg::Text(id), Arg::Text(path)]);
    }

    fn add_to_gallery(&self, path: &Path, name: &str, mime: &str, category: Category) -> Option<String> {
        let args = [Arg::Text(&path.to_string_lossy()), Arg::Text(name), Arg::Text(mime), Arg::Text(category_name(category))];
        self.text("addToGallery", &args)
    }

    fn rename_in_gallery(&self, uri: &str, name: &str) {
        self.run("renameInGallery", &[Arg::Text(uri), Arg::Text(name)]);
    }

    fn remove_from_gallery(&self, uri: &str) {
        self.run("removeFromGallery", &[Arg::Text(uri)]);
    }

    fn announce_saved(&self, id: &str, title: &str, category: Category) {
        self.run("announceSaved", &[Arg::Text(id), Arg::Text(title), Arg::Text(category_name(category))]);
    }

    fn list_folder(&self, tree: &str, folder: &str) -> Option<Vec<Entry>> {
        serde_json::from_str(&self.text("listFolder", &[Arg::Text(tree), Arg::Text(folder)])?).ok()
    }

    fn open_document(&self, uri: &str) -> Option<File> {
        let fd = self.call("openDocument", "I", &[Arg::Text(uri)], |_, value| value.i().ok()).filter(|fd| *fd >= 0)?;
        // SAFETY: `openDocument` detaches the descriptor, so this is its only owner
        Some(unsafe { File::from_raw_fd(fd) })
    }
}

fn read(env: &mut JNIEnv, text: &JString) -> String {
    if text.is_null() { String::new() } else { env.get_string(text).map(String::from).unwrap_or_default() }
}

/// A Rust panic must never cross into Java.
fn guard<T>(fallback: T, work: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(work)).unwrap_or(fallback)
}

fn give(env: &JNIEnv, text: Option<String>) -> jstring {
    text.and_then(|text| env.new_string(text).ok()).map_or(null_mut(), |text| text.into_raw())
}

macro_rules! export {
    ($name:ident ($env:ident $(, $arg:ident)*) -> $ret:ty, $fallback:expr, $body:block) => {
        #[no_mangle]
        #[allow(unused_mut)] // exports without arguments have nothing to read
        pub extern "system" fn $name<'l>(mut $env: JNIEnv<'l>, _class: JClass<'l> $(, $arg: JString<'l>)*) -> $ret {
            guard($fallback, move || {
                $(let $arg = read(&mut $env, &$arg);)*
                $body
            })
        }
    };
}

#[no_mangle]
pub extern "system" fn Java_com_grabbit_downloader_core_Core_start<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    host: JObject<'l>,
    files: JString<'l>,
    no_backup: JString<'l>,
    cache: JString<'l>,
    native_libs: JString<'l>,
) {
    guard((), move || {
        let (Ok(vm), Ok(host)) = (env.get_java_vm(), env.new_global_ref(host)) else { return };
        let [files, no_backup, cache, native_libs] =
            [files, no_backup, cache, native_libs].map(|path| PathBuf::from(read(&mut env, &path)));
        ENGINE.get_or_init(|| {
            Engine::new(Box::new(AndroidHost { vm, host }), &files, Extractor::new(&no_backup, &cache, &native_libs))
        });
    })
}

export!(Java_com_grabbit_downloader_core_Core_prepare(_env) -> (), (), {
    if let Some(engine) = ENGINE.get() {
        engine.prepare_in_background();
    }
});

export!(Java_com_grabbit_downloader_core_Core_preview(env, url) -> jstring, null_mut(), {
    give(&env, serde_json::to_string(&analyzer::instant(&url)).ok())
});

export!(Java_com_grabbit_downloader_core_Core_analyze(env, url) -> jstring, null_mut(), {
    give(&env, ENGINE.get().and_then(|engine| serde_json::to_string(&engine.analyze(&url)).ok()))
});

export!(Java_com_grabbit_downloader_core_Core_download(env, choices) -> jboolean, 1, {
    let _ = &env;
    match (ENGINE.get(), serde_json::from_str::<Vec<Choice>>(&choices)) {
        (Some(engine), Ok(choices)) => engine.start_downloads(&choices) as jboolean,
        _ => 1,
    }
});

export!(Java_com_grabbit_downloader_core_Core_toggle(env, id) -> jboolean, 1, {
    let _ = &env;
    ENGINE.get().is_none_or(|engine| engine.toggle(&id)) as jboolean
});

export!(Java_com_grabbit_downloader_core_Core_statuses(env, trees) -> jstring, null_mut(), {
    let trees: Vec<&str> = trees.lines().collect();
    let found = ENGINE.get().and_then(|engine| engine.statuses(&trees));
    give(&env, found.and_then(|statuses| serde_json::to_string(&statuses).ok()))
});

export!(Java_com_grabbit_downloader_core_Core_saveStatus(env, uri, name) -> jboolean, 0, {
    let _ = &env;
    ENGINE.get().is_some_and(|engine| engine.save_status(&uri, &name)) as jboolean
});

macro_rules! action {
    ($name:ident ($engine:ident $(, $arg:ident)*) $body:expr) => {
        export!($name(_env $(, $arg)*) -> (), (), {
            if let Some($engine) = ENGINE.get() {
                $body;
            }
        });
    };
}

action!(Java_com_grabbit_downloader_core_Core_pauseAll(engine) engine.pause_all());
action!(Java_com_grabbit_downloader_core_Core_keepLookups(engine, urls)
    engine.keep_lookups(&urls.lines().collect::<Vec<_>>()));
action!(Java_com_grabbit_downloader_core_Core_networkChanged(engine) engine.network_changed());
action!(Java_com_grabbit_downloader_core_Core_cancel(engine, id) engine.cancel(&id));
action!(Java_com_grabbit_downloader_core_Core_delete(engine, id) engine.delete(&id));
action!(Java_com_grabbit_downloader_core_Core_rename(engine, id, title) engine.rename(&id, &title));
action!(Java_com_grabbit_downloader_core_Core_updateSettings(engine, settings)
    if let Ok(settings) = serde_json::from_str::<Settings>(&settings) { engine.update_settings(settings) });

export!(Java_com_grabbit_downloader_core_Core_findLink(env, text) -> jstring, null_mut(), {
    give(&env, links::extract_url(&text))
});

export!(Java_com_grabbit_downloader_core_Core_findLinks(env, text) -> jstring, null_mut(), {
    give(&env, Some(links::extract_urls(&text).join("\n")))
});

export!(Java_com_grabbit_downloader_core_Core_startUpdates(env, files, cache, feed, version, abis) -> (), (), {
    let _ = &env;
    UPDATER.get_or_init(|| Updater::new(Path::new(&files), Path::new(&cache), &feed, &version, &abis));
});

export!(Java_com_grabbit_downloader_core_Core_updateDue(_env) -> jboolean, 0, {
    UPDATER.get().is_some_and(Updater::check_due) as jboolean
});

export!(Java_com_grabbit_downloader_core_Core_checkForUpdate(_env) -> jboolean, 0, {
    UPDATER.get().is_some_and(|updater| updater.check().is_ok()) as jboolean
});

export!(Java_com_grabbit_downloader_core_Core_availableUpdate(env) -> jstring, null_mut(), {
    let update = UPDATER.get().and_then(Updater::available);
    give(&env, update.and_then(|update| serde_json::to_string(&update).ok()))
});

export!(Java_com_grabbit_downloader_core_Core_postponeUpdate(_env) -> (), (), {
    if let Some(updater) = UPDATER.get() {
        updater.postpone();
    }
});

export!(Java_com_grabbit_downloader_core_Core_downloadUpdate(env) -> jstring, null_mut(), {
    let path = UPDATER.get().and_then(|updater| updater.download().ok());
    // Empty when the user stopped it, null when it failed
    give(&env, path.map(|path| path.map(|p| p.to_string_lossy().into_owned()).unwrap_or_default()))
});

export!(Java_com_grabbit_downloader_core_Core_updatePercent(_env) -> jint, 0, {
    UPDATER.get().map_or(0, Updater::percent)
});

export!(Java_com_grabbit_downloader_core_Core_cancelUpdate(_env) -> (), (), {
    if let Some(updater) = UPDATER.get() {
        updater.cancel();
    }
});

export!(Java_com_grabbit_downloader_core_Core_normalizeLink(env, text) -> jstring, null_mut(), {
    give(&env, Some(links::normalize(&text)))
});

export!(Java_com_grabbit_downloader_core_Core_isLink(env, text) -> jboolean, 0, {
    let _ = &env;
    links::is_valid(&text) as jboolean
});

export!(Java_com_grabbit_downloader_core_Core_quickThumbnail(env, url) -> jstring, null_mut(), {
    give(&env, Some(links::quick_thumbnail(&url)))
});

export!(Java_com_grabbit_downloader_core_Core_fallbackThumbnail(env, url) -> jstring, null_mut(), {
    give(&env, Some(links::fallback_thumbnail(&url)))
});

export!(Java_com_grabbit_downloader_core_Core_mimeType(env, extension, category) -> jstring, null_mut(), {
    give(&env, Some(links::mime_for_ext(&extension, category_from(&category)).to_string()))
});

export!(Java_com_grabbit_downloader_core_Core_renderedImages(env, page) -> jstring, null_mut(), {
    let images = scraper::parse_rendered(&page).map(|p| p.images).unwrap_or_default();
    give(&env, Some(images.iter().map(|i| format!("{} {}x{}\n", i.url, i.width, i.height)).collect()))
});

export!(Java_com_grabbit_downloader_core_Core_fetchImage(env, url) -> jbyteArray, null_mut(), {
    let fetch = || -> Option<Vec<u8>> {
        let response = http::get(&url, "", None).ok().filter(|r| r.is_success())?;
        // One byte more than allowed tells a full-size answer from a cut-off one
        response.read_up_to(MAX_THUMBNAIL_BYTES + 1).ok().filter(|b| !b.is_empty() && b.len() <= MAX_THUMBNAIL_BYTES)
    };
    let array: Option<JByteArray> = fetch().and_then(|bytes| env.byte_array_from_slice(&bytes).ok());
    array.map_or(null_mut(), |array| array.into_raw())
});
