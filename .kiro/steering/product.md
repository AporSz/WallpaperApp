# Product

WallpaperApp is a free and open-source Android app that automatically rotates the
device wallpaper, compositing a user's photos with text quotes rendered on top.
Single developer, GitHub `AporSz/WallpaperApp`.

## Priorities (in order)

Quality, privacy, and reliability come before features and speed.

- Quality: correct, well-tested code that follows the conventions below. No
  shortcuts that create debt.
- Privacy: fully local/offline. No cloud, accounts, analytics, or network calls,
  ever (see Non-goals). Nothing about the user's photos or quotes leaves the device.
- Reliability: the app must not crash, lose, or corrupt user data. Background
  rotation must behave predictably.

## What it does

- Rotates wallpaper on a schedule (WorkManager, minimum 15-minute interval) or on
  demand ("Shuffle & Apply Now").
- Picks the next image and quote with a non-repeating shuffle-bag engine: nothing
  repeats until the pool is exhausted, and the first item of a new cycle never
  matches the last item of the previous one.
- Renders the quote onto the chosen image with auto-fit text sizing, selectable
  fonts (built-in plus user-imported), 7 text color schemes, and an optional glow.
- Analyzes background contrast under the text region so the quote stays legible.
- Lets the user define the text zone with a draggable/resizable box over a live
  preview, and choose the target (home screen, lock screen, or both).
- Manages pools of quotes and images, with a ZIP export/import backup system.

## Target platform

- `minSdk = 26`, `targetSdk`/`compileSdk = 35`.
- Phones in portrait are the primary form factor. Landscape/EXIF-rotated source
  photos are rotated and center-cropped to the screen aspect ratio before rendering.

## Design intent

- Previews must match the applied wallpaper exactly: the same EXIF rotation,
  landscape handling, center-crop, contrast analysis, font sizing, and glow/shadow
  must be used in both the on-screen preview and the background renderer. Parity
  bugs between these two paths are recurring and should be treated as functional
  defects, not cosmetic ones.
- User data is precious. A render failure or a failed backup import must never
  silently delete or corrupt a user's photos or quotes.

## Non-goals

- No cloud, accounts, analytics, or network calls. The app is fully local/offline.
- No wallpaper sources beyond the user's own imported images.
