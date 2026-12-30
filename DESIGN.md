---
name: Grabbit
description: Tactile, picture-led media downloader for Android, built with Jetpack Compose and Material 3 Expressive.
colors:
  brand-red: "#D6153F"
  primary: "#4C4ECD"
  on-primary: "#FBF7FF"
  secondary-container: "#E2E0F9"
  tertiary-container: "#CCFE82"
  on-tertiary-container: "#406200"
  error: "#A8364B"
  surface: "#FCF8FE"
  surface-container: "#F0ECF6"
  surface-container-high: "#EAE7F1"
  surface-container-highest: "#E4E1ED"
  on-surface: "#32323B"
  on-surface-variant: "#5F5E68"
  dark-primary: "#C0C1FF"
  dark-on-primary: "#2A29AD"
  dark-secondary-container: "#393A4D"
  dark-tertiary-container: "#CAFB80"
  dark-error: "#F97386"
  dark-surface: "#0E0E12"
  dark-surface-container: "#191920"
  dark-surface-container-high: "#1F1F26"
  dark-surface-container-highest: "#25252E"
  dark-on-surface: "#E7E4F0"
  dark-on-surface-variant: "#ACAAB5"
typography:
  screen-title: { fontFamily: "Google Sans Flex", fontSize: "32px", fontWeight: 800, lineHeight: "40px", letterSpacing: "-0.3px" }
  sheet-title: { fontFamily: "Google Sans Flex", fontSize: "24px", fontWeight: 700, lineHeight: "32px" }
  section-title: { fontFamily: "Google Sans Flex", fontSize: "20px", fontWeight: 700, lineHeight: "28px" }
  row-title: { fontFamily: "Google Sans Flex", fontSize: "16px", fontWeight: 500, lineHeight: "22px" }
  body: { fontFamily: "Public Sans", fontSize: "16px", fontWeight: 400, lineHeight: "24px" }
  body-sm: { fontFamily: "Public Sans", fontSize: "12.5px", fontWeight: 400, lineHeight: "17px" }
rounded: { inner: "4px", tile: "16px", group: "20px", dock: "28px", panel: "36px", full: "999px" }
spacing: { group-gap: "2px", sm: "8px", md: "12px", base: "16px", lg: "24px", xl: "32px", touch-min: "48px" }
---

# Design System: Grabbit

## Overview

The user's own pictures are the loudest thing on screen. Everything around them is a quiet tonal surface that answers to the touch: it gives way under a finger, and small badges change shape when their state changes. The system follows Material 3 Expressive; the code is in `ui/theme` and `ui/components`.

## Brand

Grabbit is grab + rabbit. The logo is a rabbit whose nose is a download arrow, white on Brand Red (`#D6153F`). The red belongs to the logo and the launcher icon only, and is the same in every theme. "Grab" is the word for starting and following a download; errors and settings stay in plain words.

## Colors

Both schemes come from Material Color Utilities (spec 2025, tonal spot) with the seeds `#6366F1` and `#A3E635`. They are written out in `Color.kt`.

- **Indigo (primary):** the main action, progress, whatever is switched on.
- **Lime (tertiary container):** music, and an app update that is waiting.
- **Media types:** video is the primary container, music the tertiary container, images the secondary container. Always with an icon or a name, never color alone.
- **Error:** failures and Delete.

| Theme | How it is made |
|---|---|
| Light | the light scheme |
| Dusk | the dark scheme with its surfaces lifted 5 to 9% towards the text color |
| Dark | the dark scheme |
| Black | the dark scheme on pure black; the dock gets a 1dp outline, because a shadow cannot be seen |

"Match wallpaper colors" (Android 12+) replaces the scheme and still goes through the same four themes. Text pairs measure at least 4.5:1.

## Typography

Google Sans Flex for titles, rows and buttons; Public Sans for everything that is read. The heavier *Emphasized* styles are only for titles, the selected tab and the main action. Figures that change on screen use `tabular()`. Nothing is below 12sp.

## Layout

- **Under 600dp wide:** a floating dock, 16dp margins. The dock slides away while scrolling down and stays when a screen reader is on.
- **600dp and up:** a navigation rail, 24dp margins. Text stays within 840dp, lists of pictures within 1200dp, sheets within 640dp. Downloads uses two columns from 720dp.
- Each screen has one title. It scrolls with the content.

## Shape

- **Groups:** related rows sit together with 20dp outer corners, 4dp inner corners and a 2dp gap. No divider lines, no cards inside cards.
- **Pictures:** corners are 24% of the shorter side, without a frame.
- **Polygons:** only for the logo, sheet badges, state badges and the picture of an empty screen. Never behind text.
- Only the dock and messages float, both at 6dp.

## Motion

- All movement takes its spec from `MaterialTheme.motionScheme`: spatial springs for position and shape, effects specs for color and fading.
- `springClick` is the press for rows and tiles: 94% size, ripple and a haptic tick.
- `reveal(index)` lets the first eight rows rise into place once.
- Changing the theme opens the new one as a circle from the tapped tile.
- With animations switched off in Android, everything changes at once. Phones with little memory skip the decorative part (`LocalCalm`).
- A polygon that does not move is drawn with `polygonBackground`. Drawing it as a path holds up the first screen after a start.

## Components

- **Link card:** a pill field with Paste (Clear once something is in it), and the 56dp Grab it.
- **Grabbing now:** only while downloading. Picture, title, live status, wavy progress, Pause or Resume and Cancel.
- **Recent grabs:** only when something is saved. The four newest as still tiles right below the link card, above "Grabbing now", so a download never moves them. Holding a tile opens its options.
- **Your platforms:** a box for each place the user saves from, the most used first. The cover is made of their own newest files; there are no platform logos. Files from sites without a name are under "Other sites".
- **Shelves:** "Grabbed earlier" (videos and images that are not in Recent grabs, a new pick each day, from three files on) and "Your music". They scroll sideways to the edge of the screen.
- **Platform page:** opened from its box. Large 4:5 pictures, with filters only when there is more than one kind of file. The player stays within the platform.
- **Downloads:** search and filters appear once something is saved. A row has a 104×64dp picture, title, source, size and date.
- **Status:** All, Videos and Images above 3:4 pictures. A tap plays the status without saving it; the badge on the picture saves it and turns into a check. Before access is given, one button opens the folder picker.
- **Settings:** "Saving & playback", then "Appearance" with the four themes as tiles, then About.
- **Sheets:** badge and title, then grouped rows. Options, rename, details, qualities, files and updates are all sheets; there are no dialogs. Delete asks for a second tap.
- **Link picker:** progress until the real qualities or files are known. Files of one post are square tiles; separate links and playlist items are rows. A post is fully ticked at first, except its sound; web pages and long playlists start empty. The button says how many will be downloaded, and a failed link shows Try again.
- **Update:** a lime row at the top of Settings and a badge on its tab. The sheet has version, size, what is new, Update and Later.
- **Player:** a full-screen vertical feed on black, dark in every theme. Swipe for the next file, tap to pause, hold for 2×, double-tap a side to skip 5 seconds, pinch to fill the screen. The rest is in the 3-dots sheet.

## Do

- Keep touch targets at 48×48dp or more.
- Take every color from `MaterialTheme.colorScheme` and every icon from `Sym` (Material Symbols Rounded).
- Give a group its rows through `GroupItem(index, count)`.

## Don't

- Add helper text, slogans or lists of supported sites.
- Show empty sections, or the same figure in two places.
- Tint, blur or cover the user's pictures beyond the duration and type marks.
- Add gradients outside the player, all-caps labels or a second main action.
