# Changelog

## 1.1.0 (2026-12-23)

### Added

- Videos and songs from streaming sites download in several parts at once when the site allows it.
- Separate APKs for 64-bit and 32-bit ARM phones, next to a universal one.

### Changed

- The engine that reads links, manages downloads and runs the media tools is rewritten in Rust. The screens and player stay in Kotlin.
- The APK is 38 MB on most phones, down from 216 MB. The universal APK is 71 MB.
- The first tab is now called Grab instead of Home.
- Large photos open at screen size instead of full size, to save memory.
- The bundled yt-dlp is now version 2026.12.12.

### Removed

- Intel (x86 and x86_64) processors are no longer covered by the standard build.

## 1.0.0 (2026-12-23)

First public release.

- Save videos, songs and images from a pasted or shared link.
- See the available qualities before downloading.
- Pause, resume and cancel downloads.
- Watch and listen in a full-screen player that scrolls from file to file.
- Fixed: the app closed when swiping from an image to a video or song.
- Fixed: Grabbit could appear twice in recent apps.
