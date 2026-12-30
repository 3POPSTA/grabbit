<div align="center">

<img src="docs/logo.svg" width="112" alt="Grabbit logo: a rabbit with a download arrow for a nose">

# Grabbit

**Save videos, songs and images from links, then watch them offline.**

[![Build](https://github.com/3POPSTA/grabbit/actions/workflows/build.yml/badge.svg)](https://github.com/3POPSTA/grabbit/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/3POPSTA/grabbit)](https://github.com/3POPSTA/grabbit/releases/latest)
[![Licence](https://img.shields.io/badge/licence-GPL--3.0-blue)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84)

[**Download the APK**](https://github.com/3POPSTA/grabbit/releases/latest/download/Grabbit.apk)

</div>

| Home | Earlier files and music | One platform |
|:---:|:---:|:---:|
| <img src="docs/screenshots/home.png" width="230" alt="Home screen with the link box, four recent grabs and a box for each platform"> | <img src="docs/screenshots/home-shelves.png" width="230" alt="Rows of files grabbed earlier and of music, at the bottom of the home screen"> | <img src="docs/screenshots/platform.png" width="230" alt="Everything saved from Instagram, with large pictures"> |

| Choose files | Choose a quality | Downloads |
|:---:|:---:|:---:|
| <img src="docs/screenshots/files.png" width="230" alt="Pictures found at one link, with some of them ticked"> | <img src="docs/screenshots/quality.png" width="230" alt="Choosing a quality before downloading"> | <img src="docs/screenshots/downloads.png" width="230" alt="Downloads screen with search and filters"> |

| Status | Status preview | Player |
|:---:|:---:|:---:|
| <img src="docs/screenshots/status.png" width="230" alt="Status tab with two statuses in each row"> | <img src="docs/screenshots/status-preview.png" width="230" alt="A status open full screen, just saved to Downloads"> | <img src="docs/screenshots/player.png" width="230" alt="Full-screen player"> |

| Dark theme | Settings | About |
|:---:|:---:|:---:|
| <img src="docs/screenshots/home-dark.png" width="230" alt="Home screen in the Dark theme"> | <img src="docs/screenshots/settings.png" width="230" alt="Settings screen in the Dark theme"> | <img src="docs/screenshots/about.png" width="230" alt="About screen with the version, links and privacy"> |

<div align="center"><sub>Big Buck Bunny and Sintel © Blender Foundation, <a href="https://creativecommons.org/licenses/by/3.0/">CC BY 3.0</a>. The other pictures were drawn for these screenshots.</sub></div>

## Features

- **A home page made of your own files:** a box for every platform you save from, such as Instagram or TikTok. Tap one to see and play everything from there. Below are files you grabbed earlier, picked anew each day, and your music.
- **Any link:** paste it, or use Share → Grabbit in another app. It recognises YouTube, Instagram, TikTok, Facebook, X, Pinterest, Reddit, SoundCloud, Vimeo and more, and also looks for media on ordinary web pages.
- **Several links at once:** paste or share a text with more than one link. Grabbit looks them all up, and you tick what you want.
- **Every file in a post:** a post with several photos and videos shows them all, so you choose which ones to save.
- **Quality first:** the real choices for that link are loaded before you pick one, with sizes where the site gives them. Songs can be saved as M4A or MP3.
- **Download control:** live speed and progress, with pause, resume and cancel. Three downloads run at a time and the rest wait their turn, so the phone stays quick.
- **Scrolling player:** swipe between videos, songs and images. Tap to pause, hold for 2× speed, double-tap a side to skip 5 seconds, or turn on auto scroll.
- **Whole pictures:** the player shows every video and image in full. Pinch out to fill the screen.
- **WhatsApp statuses:** the Status tab lists the statuses you have watched, with filters for videos and images. Tap one to play it without saving it, and download only the ones you want to keep. Choose the WhatsApp folder once to give Grabbit access.
- **Your files:** search, filter, rename, share and delete. On Android 10 and newer, each file is also copied to a Grabbit folder in your phone's Movies, Music or Pictures.
- **Your look:** light, dusk, dark or black, in Grabbit's colours or matched to your wallpaper (Android 12+).
- **Updates itself:** Grabbit tells you when a new version is out and installs it when you tap Update. Choose Later and it waits in Settings.
- **No ads, no account and no tracking.** Settings → About Grabbit shows the version, the privacy notes and the licences.

A site can change at any time, so some links may stop working. Private posts and paid content are not supported.

## Install

You need a phone, tablet or Chromebook with Android 8.0 or newer. ARM processors (almost every phone) and 64-bit Intel or AMD processors are covered.

1. On your phone, download [Grabbit.apk](https://github.com/3POPSTA/grabbit/releases/latest/download/Grabbit.apk) (65 MB).
2. Open the file. If Android asks, allow your browser to install unknown apps.
3. Tap **Install**. If you already have Grabbit from this page, it updates and keeps your files.

From version 1.3.0 on you do this only once: later versions are offered inside the app. The first time, Android asks you to allow Grabbit to install apps.

`Grabbit.apk` works on every supported device. If you know your processor type, a smaller file does the same:

| File | For | Size |
|---|---|---|
| [Grabbit-arm64-v8a.apk](https://github.com/3POPSTA/grabbit/releases/latest/download/Grabbit-arm64-v8a.apk) | Most phones from recent years | 23 MB |
| [Grabbit-armeabi-v7a.apk](https://github.com/3POPSTA/grabbit/releases/latest/download/Grabbit-armeabi-v7a.apk) | Older 32-bit phones | 22 MB |
| [Grabbit-x86_64.apk](https://github.com/3POPSTA/grabbit/releases/latest/download/Grabbit-x86_64.apk) | Chromebooks and emulators with an Intel or AMD processor | 25 MB |

Most of the size is the media tools that Grabbit carries (Python, yt-dlp and FFmpeg). The few devices with a 32-bit Intel processor can use [version 1.0.0](https://github.com/3POPSTA/grabbit/releases/tag/v1.0.0). The [changelog](CHANGELOG.md) lists what is new.

## How it works

```mermaid
flowchart LR
    A[Pasted or shared link] --> B[Read the link]
    B --> C[Show the files or qualities]
    C --> D[Download]
    D --> E[Save the file and its cover]
    E --> F[Downloads list and player]
```

1. **Read the link.** The Rust engine asks yt-dlp what the link offers. For ordinary pages it also reads the page itself, and `RenderedPageImageFinder` loads pages that only add their images with JavaScript.
2. **Choose.** `LinkPickerSheet` shows the qualities of one file, or the files of a post or of several links.
3. **Download.** The engine fetches files in several parts at once when the server allows it. FFmpeg joins picture and sound or converts to MP3, and yt-dlp handles live streams and other special cases. A foreground service keeps downloads running when you leave the app.
4. **Save.** Files are stored in the app's private folder, and on Android 10+ `MediaStoreExporter` copies them to the shared media folders.
5. **Play.** `ReelsPlayer` shows everything in one feed, using a single Media3 ExoPlayer.

**Updates.** About once a day the engine asks GitHub for the newest release. When you tap Update, it downloads the APK for your processor and compares it with the checksum GitHub publishes. `AppUpdater` then makes sure it is a newer Grabbit signed with the same key and hands it to Android.

yt-dlp checks for its own updates at most once a day, so fixes for changed sites can arrive without a new version of Grabbit.

## Project structure

```
rust/                      The engine
├── src/
│   ├── engine.rs          Downloads: start, pause, resume, save, list
│   ├── analyzer.rs        Finds out what a link offers
│   ├── posts.rs           Reads photo posts of TikTok, Imgur and Bluesky
│   ├── download.rs        Fetches one file in several parts
│   ├── extractor.rs       Unpacks, runs and updates yt-dlp and FFmpeg
│   ├── scraper.rs         Reads media out of ordinary web pages
│   ├── statuses.rs        Finds WhatsApp statuses
│   ├── updates.rs         Finds and fetches new versions of Grabbit
│   └── android.rs         The bridge to the app
├── pack/                  Makes the compressed Python, FFmpeg and yt-dlp archive,
│                          without the parts of them that Grabbit never uses
└── tests/                 Tests, including downloads from a local server
app/src/main/java/com/grabbit/downloader/
├── MainActivity.kt        The only screen host; receives shared links
├── core/                  The other end of the bridge
├── data/                  Library, covers, gallery, sharing, notifications, app updates
├── service/               Foreground service for running downloads
└── ui/
    ├── GrabbitViewModel.kt
    ├── screens/           Grab, one platform, Status, Downloads, Settings and About
    ├── player/            Full-screen scrolling player
    ├── components/        Link picker, sheets, rows, buttons, navigation
    └── theme/             Colours, type, icons and motion
app/src/test/              Unit tests for the screens
```

The engine is written in Rust. The screens, player, notifications and gallery depend on Android's own libraries, so they are written in Kotlin. The two sides talk through `android.rs` and `core/`.

**Built with** Rust, Kotlin, Jetpack Compose, Material 3 and Media3. The Python and FFmpeg programs come from [youtubedl-android](https://github.com/JunkFood02/youtubedl-android).

[PRODUCT.md](PRODUCT.md) describes what the app is for, and [DESIGN.md](DESIGN.md) describes how it looks.

## Build from source

You need JDK 17 or newer, the Android SDK (platform 37), NDK 28.2.13676358 and [Rust](https://rustup.rs) with the Android targets. On Windows, Rust also needs a C compiler for your computer, such as the Visual Studio build tools.

Add the Android targets once:

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
```

Then open the folder in Android Studio and press **Run**, or use a terminal:

```bash
git clone https://github.com/3POPSTA/grabbit.git
cd grabbit
./gradlew :app:assembleRelease                # app/build/outputs/apk/release
./gradlew :app:testDebugUnitTest              # test the screens
cargo test --workspace --manifest-path rust/Cargo.toml    # test the engine
```

The first build downloads yt-dlp, checks it against a fixed checksum, and takes several minutes. It makes one APK for each processor type and a universal one. To build for one type only, which is faster, add for example `-Pgrabbit.abis=arm64-v8a`. To try updates against a server of your own, add `-Pgrabbit.updateFeed=<address>`.

An APK you build yourself is signed with your own key. Android will not install it over the one from the Releases page, so uninstall that first. For the same reason it cannot update itself from there. Uninstalling also removes the files kept inside Grabbit.

## Permissions

| Permission | Why |
|---|---|
| Internet, network state | Read links, download, and respect "Save on Wi-Fi only" |
| Notifications | Show progress and tell you when a file is saved |
| Foreground service, wake lock | Keep downloads and music going in the background |
| Install and update apps | Install new versions of Grabbit when you tap Update; nothing else is ever installed |

The Status tab reads only the folder you choose in Android's folder picker.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Found a problem? [Open an issue](https://github.com/3POPSTA/grabbit/issues/new/choose).

## Responsible use

Only download media that you own or have permission to save, and follow the terms of the site it comes from. Grabbit is not affiliated with any of the services named here.

## Licence

[GNU GPL v3.0](LICENSE), the same licence as youtubedl-android, whose Python and FFmpeg programs Grabbit carries. The bundled fonts (Google Sans Flex and Public Sans) are under the SIL Open Font License.
