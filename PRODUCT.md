# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

Everyday Android phone users saving videos and songs from social links or web pages to watch and listen offline, primarily one-handed on the go.

## Product Purpose

Grabbit turns any copied or shared media link into an offline video or song file in a few clear taps—paste or share one or more links, pick a quality or the files of a post, track live download progress, and play saved items without an internet connection.

## Positioning

A single calm, jargon-free Android app combining on-device multi-platform link extraction (YouTube, Instagram, TikTok, Facebook, Pinterest, X, Threads, Reddit, SoundCloud, Vimeo, and arbitrary web pages), parallel chunked HTTP downloads, file-by-file choice for posts and several links, pre-fetched quality selection with real estimated sizes, automatic thumbnail caching, and a built-in Media3 offline player—with zero fake placeholders, ads, or exposed codec/CLI terminology.

## Operating Context

- Used on compact Android phones one-handed (often interrupted, on mobile data or Wi-Fi) and on wider tablets/foldables.
- Links frequently arrive via clipboard auto-paste or Android `ACTION_SEND` share sheets from browsers and social apps.
- Saved media lives locally in app storage (`filesDir/vault`) with MediaStore exports to `Movies/Grabbit`, `Music/Grabbit` and `Pictures/Grabbit`.

## Capabilities and Constraints

- **Must preserve all 4 top-level destinations:** `Grab` (paste/share input for one or more links, active transfers with live speed & pause/resume/cancel, recently saved preview, a box and page for each platform saved from, shelves of earlier files and music), `Status` (WhatsApp statuses already watched on this phone, `All`/`Videos`/`Images` filters, tap to play without saving, download button on the picture and a round one above the progress bar in the player), `Downloads` (search, `All`/`Videos`/`Music`/`Images` filters, saved media library with thumbnails, options sheet, rename/details/share/delete), and `Settings` (Wi-Fi only, auto-paste links, keep music playing, default video quality, notify when saved, Light/Dusk/Dark/Black themes, wallpaper colors, a row and tab badge while an app update is waiting, and an About page with update check, version, links, privacy and licences).
- **Must support Dynamic Color (Material You)** as a user-selectable option alongside Grabbit's custom theme on Android 12+.
- **Adaptive layouts** for both compact phones (`< 600dp`) and wider tablets/foldables (`>= 600dp`).
- **Must preserve core flows:** `LinkPickerSheet` on `Grab it`, with a checklist of files when a post or several links hold more than one, or the qualities of a single file (360p/380p, 480p, 720p, 1080p, 1440p, 4K, Original, M4A Original, MP3 High/Compact), real cached thumbnails (video frame, embedded artwork, or platform thumbnail), live speed/progress telemetry, and the full-screen `ReelsPlayer` feed with `ExoPlayer`, `MediaSession`, swipe between files, tap to pause, hold for 2×, double-tap `-5s`/`+5s`, and a 3-dots menu (share, details, speed, auto scroll, delete).
- **Honest lookups:** a cover picture is never offered in place of the video or post it belongs to; a failed lookup says why and can be tried again.
- **App updates:** a new version announces itself once (`Update` / `Later`), then stays reachable from `Settings`. An update is only installed when its checksum, package, version and signing key are right.
- **At most 3 downloads and 2 link lookups run at once,** so low-memory phones stay responsive.
- **No regressions:** Do not break extraction, scraping, parallel HTTP downloading, persistence serialization, or the tests in `rust/tests` and `app/src/test`.

## Brand Commitments

- **App name:** Grabbit (grab + rabbit): quick to grab any link.
- **Logo:** a rabbit whose nose is a download arrow (`ic_grabbit.xml`), white on play red.
- **Voice:** Plain-English, everyday language with zero technical jargon (never expose `yt-dlp`, `FFmpeg`, `HLS`, `DASH`, codec strings, or internal errors in user-facing copy). The one exception is the open-source list on the About page, which has to name the software it credits.

## Evidence on Hand

- Existing Jetpack Compose + Material 3 Android codebase under `app/src/main/java/com/grabbit/downloader/`.
- Real native download engine in Rust (`rust/`), which runs `yt-dlp`, `FFmpeg` and `QuickJS`.
- Passing engine tests (`rust/tests`) and screen tests (`app/src/test`).
- No marketing testimonials, user analytics, or commercial pricing claims exist—do not fabricate any.

## Product Principles

1. **One-handed clarity first:** Primary actions and quality choices sit comfortably in the thumb zone with minimal taps from link to playback.
2. **Real status, plain words:** Show actual download speed, percentage, quality badge, duration, and thumbnail with honest error recovery—never fake progress or jargon.
3. **Zero broken promises:** Every visible control works end-to-end; saved files, preferences, and active transfers survive restarts cleanly.
4. **Calm efficiency:** Fast feedback without decorative clutter, keeping active downloads and saved media easy to scan at a glance.

## Accessibility & Inclusion

- Minimum `48×48dp` touch targets with `>= 8dp` spacing between adjacent interactive controls.
- WCAG AA contrast (`>= 4.5:1` for body/placeholder text, `>= 3:1` for large text and controls) in all four themes.
- Scalable `sp` typography verified cleanly at `1.3x` system font scale without clipped labels or hidden actions.
- Proper Android Back gesture/button handling and edge-to-edge system bar + IME insets.
- Light, Dusk, Dark and Black themes, each with optional Android Dynamic Color. Android's "remove animations" setting is respected.
