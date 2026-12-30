# Changelog

## 1.5.0 (2026-12-30)

### Added

- The Grab tab shows a box for every platform you have saved from. Tap one to see and play everything from there.
- Shelves with files you grabbed earlier, a new pick each day, and with your music.

### Changed

- Recent grabs shows four files and stays right below the link, also while something downloads. Hold one for its options.
- A smaller download: parts of Python that Grabbit never uses are left out, and the media tools are packed more tightly.
- Pictures on the Grab tab load as you scroll to them, and stay in memory longer on phones that have room for them.
- Saving several files at once writes to storage less often.
- Pages with many pictures are read faster.

### Fixed

- A cancelled download could leave its unfinished files behind.
- Videos from an ordinary web page could show an internal name instead of no name.

## 1.4.0 (2026-12-26)

### Added

- Four themes: Light, Dusk, Dark and Black. A phone that used dark mode stays dark.

### Changed

- A new look for every screen, sheet and the player: grouped rows, new colors and type, and controls that move under your finger. Android's setting to remove animations is respected.
- The tabs sit in a floating bar that makes room while you scroll down.
- Renaming, details and the file menu open as sheets instead of pop-up windows.
- Settings are in two groups, and the default video quality is one tap instead of a menu.
- Search and filters appear in Downloads once something is saved.

### Removed

- The second storage display. Free space is shown on the Grab tab.

## 1.3.0 (2026-12-26)

### Added

- Posts with several photos and videos show every file, and you choose which ones to download. Playlists list their first 100 items.
- Several links at once: paste or share a text with more than one link, tick what you want and download it together.
- Grabbit updates itself. It looks for a new version about once a day, checks the download and installs it when you tap Update. After Later, the update waits in Settings with a badge on the tab.
- Photo posts from TikTok (with their sound), Bluesky and Imgur albums.

### Changed

- The download button for a WhatsApp status is a round icon above the progress bar instead of a pill at the top.
- Three downloads run at the same time and the rest wait their turn.
- Posts on X that hold both videos and photos now offer both.

### Fixed

- When Instagram, TikTok, YouTube or Bluesky could not be read, the app offered the cover picture as if it were the post. It now tries once more, then says what went wrong.
- A YouTube link that is refused fails much sooner.
- Closing a link stops looking it up at once, so it no longer holds up the next one.
- Photos and other small files carry on after a dropped connection, as large files already did.

## 1.2.0 (2026-12-24)

### Added

- A Status tab that shows the WhatsApp statuses you have watched, two in a row, with All, Videos and Images filters. Tap one to play it without saving it, and use Download to keep it. You choose the WhatsApp folder once; no storage permission is needed.
- About Grabbit, in Settings: the version, what is new, how to report a problem, privacy, responsible use and the open-source software inside the app.
- An APK for 64-bit Intel and AMD devices. The universal APK covers them too.

### Changed

- The APK is 24 MB on most phones, down from 38 MB. The universal APK is 67 MB and now covers three processor types. Parts of the media tools that Grabbit never uses are left out.
- Recent grabs are rows like those in Downloads instead of a sideways row of cards.
- The player shows every video and image whole, with black bars where needed. Pinch out to fill the screen.
- The player keeps at most 10 seconds of a video in memory instead of 50.

### Fixed

- A song paused while it was being converted to MP3 could be saved unconverted.
- A lost connection near the end of a download now says so instead of "Could not save".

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
