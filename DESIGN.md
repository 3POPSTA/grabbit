---
name: Grabbit
description: Poster-led, flat, bold media downloader for Android built with Jetpack Compose and Material 3.
colors:
  play-red: "#D6153F"
  play-red-wash: "#FFE3E8"
  play-red-ink: "#8E0B28"
  midnight: "#0F0F23"
  ground: "#F7F7F9"
  card: "#FFFFFF"
  control: "#E9E9EF"
  ink: "#0F0F23"
  ink-muted: "#56566B"
  paused-amber: "#8A4B00"
  music-violet: "#5B3FD6"
  music-violet-wash: "#EBE7FF"
  image-blue: "#0B5FB3"
  image-blue-wash: "#DEEDFD"
  danger: "#B3261E"
  danger-wash: "#FCE4E2"
  dark-play-red: "#FF5C78"
  dark-play-red-wash: "#4A1522"
  dark-play-red-ink: "#FFD9DF"
  dark-midnight: "#1A1A26"
  dark-ground: "#0A0A10"
  dark-card: "#15151E"
  dark-control: "#262633"
  dark-ink: "#F8FAFC"
  dark-ink-muted: "#A9AFC0"
  dark-paused-amber: "#F6B65C"
  dark-music-violet: "#B7A6FF"
  dark-music-violet-wash: "#2B2350"
  dark-image-blue: "#86BDF8"
  dark-image-blue-wash: "#12304F"
  dark-danger: "#FFB4AB"
  dark-danger-wash: "#5A1717"
typography:
  display: { fontFamily: "Archivo", fontSize: "30px", fontWeight: 700, lineHeight: "36px", letterSpacing: "-0.6px" }
  headline: { fontFamily: "Archivo", fontSize: "22px", fontWeight: 700, lineHeight: "28px", letterSpacing: "-0.3px" }
  title: { fontFamily: "Archivo", fontSize: "16px", fontWeight: 600, lineHeight: "22px", letterSpacing: "-0.1px" }
  body: { fontFamily: "Public Sans", fontSize: "16px", fontWeight: 400, lineHeight: "24px" }
  body-sm: { fontFamily: "Public Sans", fontSize: "13px", fontWeight: 400, lineHeight: "18px" }
  label-lg: { fontFamily: "Public Sans", fontSize: "16px", fontWeight: 600, lineHeight: "20px" }
  label-sm: { fontFamily: "Public Sans", fontSize: "13px", fontWeight: 600, lineHeight: "17px" }
  mono-sm: { fontFamily: "JetBrains Mono", fontSize: "12.5px", fontWeight: 500, lineHeight: "18px", fontFeature: "tnum" }
  tabular-badge: { fontFamily: "JetBrains Mono", fontSize: "12px", fontWeight: 500, lineHeight: "16px", fontFeature: "tnum" }
rounded: { xs: "8px", sm: "12px", md: "18px", lg: "24px", xl: "28px", full: "999px" }
spacing: { xs: "4px", sm: "8px", md: "12px", base: "16px", lg: "20px", xl: "28px", touch-min: "48px" }
---

# Design System: Grabbit

## Overview

**Creative North Star: "The Poster Shelf"**

The user's own pictures are the loudest thing on screen. Everything around them is flat and neutral, and one red marks the next thing to tap. The direction comes from the ui-ux-pro-max matches for file transfer (flat, neutral, color-coded file types) and video streaming (poster-led, midnight and play red).

## Brand

Grabbit is grab + rabbit. The logo is a rabbit whose nose is a download arrow, one color with the eyes and arrow cut out. It appears on the launcher, notifications, Grab screen title, tablet rail and About page. "Grab" is the word for starting and following a download; errors and settings stay in plain words.

## Colors

- **Play Red** (`#D6153F` light / `#FF5C78` dark): the primary action, active progress, the selected tab and video.
- **Midnight** (`#0F0F23` light / `#1A1A26` dark): the Save panel on the Grab screen. Selected filters use the strongest neutral: midnight in light, near-white in dark.
- **Media types:** video is red, music is violet (`#5B3FD6` light / `#B7A6FF` dark), images are blue (`#0B5FB3` light / `#86BDF8` dark). Always paired with an icon or format name, never color alone.
- **Paused Amber** (`#8A4B00` light / `#F6B65C` dark): paused and waiting for Wi-Fi.
- **Danger** (`#B3261E` light / `#FFB4AB` dark): failures and Delete.
- **Neutrals:** ground (`#F7F7F9` light / `#0A0A10` dark), card (`#FFFFFF` light / `#15151E` dark), control (`#E9E9EF` light / `#262633` dark), text (`#0F0F23` light / `#F8FAFC` dark), muted text (`#56566B` light / `#A9AFC0` dark).

All text pairs measure at least 4.5:1 in both themes. Icons and control shapes measure at least 3:1. With "Match wallpaper colors" on, Android supplies every color except success, music and image.

## Typography

Archivo for titles, Public Sans for reading and buttons, JetBrains Mono only for figures that change or line up: free space, live progress, durations and format badges. Body text and buttons are 16sp; nothing is below 12sp.

## Layout

- **Phones (under 600dp):** bottom navigation, 16dp margins.
- **Tablets and foldables (600dp and up):** 88dp navigation rail, 28dp margins, content capped at 720dp (880dp for Downloads, in two columns). The title shares the content's column.
- 28dp between sections, 12dp inside a group.
- Each screen has one 30sp title in the top bar and never repeats it below.

## Elevation and shape

No shadows, card borders or divider lines. Surfaces separate by tone and spacing. Outlines appear only for focus and selection. Badges 8dp, thumbnails 12 to 16dp, fields and buttons 18dp (16dp in dialogs), cards 24dp, sheets, dialogs and the Save panel 28dp.

## Components

- **Save panel:** midnight block with a 64dp link field, an icon-only Paste (becomes Clear) and a 60dp red Grab it.
- **Grabbing now:** only while downloading. Thumbnail, title, 48dp round Pause/Resume and Cancel, 10dp progress bar, live status line.
- **Recent grabs:** only when something is saved. The three newest, in the same rows as Downloads.
- **Downloads row:** its own card, 128×72dp picture, title, format badge and size, then source and date.
- **Status tab:** All, Videos and Images pills above 3:4 pictures, newest first, two in a row (four on wide screens). A tap plays the status without saving it; the red arrow on the picture saves it and becomes a check. Before access is given, one button opens the folder picker.
- **Quality picker:** opens on tap, shows progress until the real qualities are known, then two columns of tiles. Pictures get one column with previews.
- **File picker:** the same sheet when there is more than one file. Files of one post are square tiles with a check mark, type icon and quality; separate links and playlist items are rows with their names. A post is fully ticked at first, except its sound; web pages and long playlists start empty. The button says how many will be downloaded. Links still being looked up show a bar in their place, and a failed one shows Try again.
- **Update sheet:** logo, version, size, up to six points of what is new, then one Update button and Later. While downloading, a progress line and Stop. An update that was put off is a red-tinted row at the top of Settings and a badge on its tab.
- **Navigation:** four tabs, wash pill on the selected one. The active count appears on Grab; a waiting app update puts a 1 on Settings.
- **About:** opens from the last card in Settings, with a back arrow in the title bar. The 72dp logo, version and maker come first, then one card of links, short privacy and responsible-use notes, and the open-source list.
- **Player:** a full-screen vertical feed of the list it was opened from; every file is shown whole on black (in a centred 9:16 column on wide screens). Back, name, source and the 3 dots sit at the top; only the progress line is at the bottom. Swipe for the next file, tap to pause, hold for 2×, double-tap a side to skip 5 seconds, pinch out to fill the screen or in to see the whole picture again. Everything else is in the 3-dots sheet: Share, Details, Speed, Auto scroll, Delete. A WhatsApp status also has a round 56dp red download button, icon only, at the right above the progress line; it turns into a spinner and then a grey check. It hides while 2× is held, and its sheet has only Speed and Auto scroll.

## Do

- Keep touch targets at 48×48dp or more with 8dp between them.
- Take every color from `GrabbitThemeTokens.colors` (the player uses `DarkGrabbitPalette`).
- Keep motion between 140 and 200ms and tied to a change of state.
- Call `SheetSystemBars()` in every bottom sheet and keep `DarkSystemBars()` in the player.

## Don't

- Add helper text, slogans or lists of supported sites.
- Show empty sections or a number on the Downloads tab.
- Tint, blur or cover the user's pictures beyond the duration and type marks.
- Add gradients, shadows, all-caps labels or cards inside cards.
