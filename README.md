# WallpaperApp

A free and open-source Android app that rotates your wallpaper, compositing your
own photos with text quotes rendered on top.

## Features

- **Scheduled or on-demand rotation** — rotate the wallpaper periodically in the
  background (WorkManager, 15-minute minimum interval) or instantly with
  "Shuffle & Apply Now".
- **Non-repeating shuffle** — a shuffle-bag engine picks the next image and quote
  so nothing repeats until the pool is exhausted, and a new cycle never starts with
  the item that just ended the previous one.
- **Quote compositing** — draws the quote onto the chosen photo with auto-fit text
  sizing, selectable fonts (built-in plus your own imported fonts), 7 text color
  schemes, and an optional glow.
- **Contrast-aware text** — analyzes the background under the text region so the
  quote stays legible.
- **Zone editor** — position and size the text with a draggable box over a live
  preview, and target the home screen, lock screen, or both.
- **Pools & backup** — manage your quotes and images, and export/import them as a
  ZIP archive.

## Privacy

The app is fully local and offline. It has no cloud, accounts, analytics, or
network calls, and it declares no `INTERNET` permission — nothing about your photos
or quotes leaves the device.

## Tech stack

- **Language:** Kotlin 2.0.21 (JVM target 17)
- **UI:** Jetpack Compose (BOM 2024.11.00), Material 3, single-Activity
- **Build:** Android Gradle Plugin 8.13.2, Gradle 8.13, KSP; version catalog in
  `gradle/libs.versions.toml`
- **Persistence:** Room 2.6.1 (database version 3), DataStore Preferences 1.1.1
- **Background work:** WorkManager 2.10.0
- **Images:** Coil 2.7.0, AndroidX Palette 1.0.0, ExifInterface
- **DI:** manual, via `di/AppContainer.kt` (no Hilt/Dagger)
- **SDK:** `minSdk 26`, `targetSdk`/`compileSdk 35`

## Architecture

Clean Architecture with a strict dependency direction: `ui → domain ← data`. The
`domain` layer is pure Kotlin and does not depend on the `data` layer or Android
framework types.

```
app/src/main/java/com/example/wallpaperapp/
├── domain/     Pure Kotlin: models, repository interfaces, engines
│               (ShuffleEngine, ContrastAnalyzer, WallpaperRenderer),
│               and the RotateWallpaperUseCase orchestrator.
├── data/       Room (entities, DAOs, WallpaperDatabase), DataStore,
│               ZIP backup, FontStorageManager, ShuffleBagEngine.
├── graphics/   Android rendering: CanvasWallpaperRenderer,
│               PaletteContrastAnalyzer, QuoteTextCanvasDrawer,
│               AndroidWallpaperApplier.
├── ui/         Compose screens by feature (dashboard, pools, zone,
│               color, font, settings), each with a *Screen + *ViewModel.
├── worker/     WallpaperWorker (CoroutineWorker) + WorkManagerScheduler.
└── di/         AppContainer (manual dependency wiring).
```

## Building

**Prerequisites**

- Android SDK
- A JDK in the 17–23 range. JDK 21 is verified; note that a very recent
  system-default JDK (e.g. 24+) is too new for Gradle 8.13 and the build will fail
  under it. Point the build at a compatible JDK via `JAVA_HOME`, for example:

  ```bash
  export JAVA_HOME=/path/to/jdk-21
  ```

**Common commands**

```bash
./gradlew compileDebugKotlin     # compile
./gradlew testDebugUnitTest      # JVM unit tests
./gradlew assembleDebug          # debug APK -> app/build/outputs/apk/debug/
```

**Release builds**

Release signing is configured from environment variables (`KEYSTORE_FILE`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). If `KEYSTORE_FILE` is not set,
the release build falls back to the debug keystore — so any release artifact built
without those variables is debug-signed and must not be published.

## Continuous integration

GitHub Actions runs build, unit tests, and lint (`ci.yml`), plus CodeQL and
Dependency Review; Dependabot keeps dependencies updated.

## Development

This project is an experiment in AI-driven development. The author directed the
entire project exclusively by writing prompts to AI agents and reviewing and
deciding on the output — they did not write any of the application code themselves.
A planning agent turned prompts into implementation plans; an execution agent wrote,
tested, and committed the code. The workflow it runs on — steering files that encode
the project's conventions, issue-driven fixes, a test-and-verify discipline, and
PR-based review — is part of what this repository demonstrates.

## License

Not yet chosen — see the repository. A `LICENSE` file has not been added; until one
is, the project's open-source terms are to be determined.
