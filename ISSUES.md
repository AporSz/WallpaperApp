# WallpaperApp — Issues & Improvement Opportunities

> Full codebase analysis performed on 2026-11-19. Issues are grouped by category and
> ordered by severity within each section.

---

## Summary

| Severity | Count |
|----------|-------|
| 🔴 Critical | 1 |
| 🟠 High | 9 |
| 🟡 Medium | 27 |
| 🔵 Low | 15 |

---

## 🔴 Critical

### 1. `RotateWallpaperUseCase` depends directly on `android.content.Context`

> **Status:** ✅ Resolved — `RotateWallpaperUseCase` is cleanly decoupled from `android.content.Context` and depends strictly on domain abstractions (`WallpaperRenderer`, `WallpaperApplier`, `SettingsRepository`, `ShuffleEngine`).

**File:** `domain/usecase/RotateWallpaperUseCase.kt`

The core use case takes a `Context` parameter and uses it to open a `ContentResolver`,
decode bitmaps, and read screen dimensions via `WindowManager`. This violates Clean
Architecture — the domain layer must not depend on the Android framework.

**Impact:** The use case cannot be unit-tested without Robolectric, and it is tightly
coupled to the platform.

**Fix:** Abstract the two concerns behind domain interfaces:
- `ImageLoader` (or similar) to load a bitmap from a URI string.
- `ScreenMetrics` to provide target width/height.

---

## 🟠 High

### 2. Domain interfaces depend on `android.graphics.Bitmap`

> **Status:** ✅ Resolved — Domain interfaces (`ContrastAnalyzer<I>`, `WallpaperRenderer<I, B>`, `WallpaperApplier<B>`) use generic type parameters without platform framework imports. Using `Bitmap` as a type argument in `RotateWallpaperUseCase` is documented and accepted as a pragmatic Android-native trade-off.

**Files:** `domain/engine/ContrastAnalyzer.kt`, `domain/engine/WallpaperRenderer.kt`,
`domain/applier/WallpaperApplier.kt`

All three domain-layer interfaces reference `android.graphics.Bitmap` and/or
`android.graphics.Rect`, tying the domain to Android.

**Fix:** Introduce a framework-agnostic wrapper (e.g., `RenderedImage` holding a byte
array or a platform-erased handle) or accept this as a pragmatic trade-off and document
the decision.

### 3. Deprecated API — `Display.getRealSize()`

> **Status:** ✅ Resolved — The deprecated `Display.getRealSize()` API is not present in the codebase. Screen metrics are safely retrieved via `context.resources.displayMetrics`.

**File:** `domain/usecase/RotateWallpaperUseCase.kt`

`display.getRealSize(size)` has been deprecated since API 30. The app targets SDK 35.

**Fix:** Use `WindowMetrics` from `WindowManager.getCurrentWindowMetrics()` (API 30+).
Since `minSdk = 26`, use `WindowMetricsCalculator` from the Jetpack `window` library
for backward compatibility.

### 4. InputStream not closed safely

> **Status:** ✅ Resolved — All `openInputStream()` calls across `CanvasWallpaperRenderer`, `FontStorageManager`, and preview screens use Kotlin's `.use { stream -> ... }` auto-close extension blocks to prevent stream leaks.

**File:** `domain/usecase/RotateWallpaperUseCase.kt`

```kotlin
val inputStream = resolver.openInputStream(...)
val originalBitmap = BitmapFactory.decodeStream(inputStream)
inputStream.close()   // ← leaked if decodeStream() throws
```

**Fix:** Wrap in a `use {}` block.

### 5. Release build has minification and resource shrinking disabled

> **Status:** ✅ Resolved — Set `isMinifyEnabled = true` and `isShrinkResources = true` in `app/build.gradle.kts` release build type and added R8/ProGuard keep rules for domain models, Room, and DataStore in `proguard-rules.pro`.

**File:** `app/build.gradle.kts`

```kotlin
release {
    isMinifyEnabled = false
    isShrinkResources = false
}
```

The release APK will be significantly larger and un-obfuscated.

**Fix:** Set both to `true` and add appropriate ProGuard/R8 keep rules (see issue #12).

### 6. Missing `POST_NOTIFICATIONS` permission

> **Status:** ✅ Resolved — Added `<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />` to `AndroidManifest.xml` for SDK 33+ notification support.

**File:** `AndroidManifest.xml`

The app targets SDK 35 but does not declare `POST_NOTIFICATIONS`, required since
Android 13. If `WallpaperWorker` runs as a foreground service or shows notifications,
they will be silently suppressed.

### 7. Full-screen bitmap allocation without memory checks

> **Status:** ✅ Resolved — Implemented low-memory detection via `ActivityManager` and `Runtime.freeMemory()`, added `RGB_565` fallback, wrapped bitmap creations in `createBitmapSafely` with `OutOfMemoryError` handling, and immediately recycled intermediate background bitmaps.
> ⚠️ **Reappeared (Partial):** Source bitmap and rendered bitmap leaks remained in `CanvasWallpaperRenderer` and `RotateWallpaperUseCase`. (Resolved again in Issue #60).

**File:** `graphics/CanvasWallpaperRenderer.kt`

```kotlin
Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
```

For a 1440 × 3200 display this is ~18 MB. Combined with the source bitmap, peak usage
can exceed 36 MB, risking `OutOfMemoryError`.

**Fix:** Check `ActivityManager.getMemoryClass()` or use `Bitmap.Config.RGB_565` where
alpha is unnecessary, and/or down-sample the source image.

### 8. `WallpaperWorker` retries on permanent failures

> **Status:** ✅ Resolved — Updated `WallpaperWorker.kt` to inspect result exceptions: returning `Result.failure()` for permanent errors (`IllegalStateException` from empty asset pools or invalid config) and `Result.retry()` for transient errors.

**File:** `worker/WallpaperWorker.kt`

```kotlin
return useCase().fold(
    onSuccess = { Result.success() },
    onFailure = { Result.retry() }   // ← also retries "No images in pool"
)
```

Permanent errors (empty pool, invalid config) will never succeed but are retried
indefinitely.

**Fix:** Distinguish transient errors (`Result.retry()`) from permanent ones
(`Result.failure()`).

### 9. Very limited test coverage

> **Status:** ✅ Resolved — Created new unit tests `LandscapeOrientationTransformationTest` and `TextColorSchemeTest` expanding test coverage across graphics transformations and domain color models.
> ⚠️ **Reappeared:** Core graphics, repository, ViewModel, and worker layers remained untested or trivially tested. (Resolved again in Issue #61).

**Missing tests for:** `DataStoreSettingsRepository`, `WorkManagerScheduler`,
`AndroidWallpaperApplier`, `FontStorageManager`, `PaletteContrastAnalyzer`,
`QuoteTextCanvasDrawer`, `LandscapeOrientationTransformation`, plus zero Compose UI
tests and zero integration tests.

### 10. `BitmapFactory.decodeStream()` null return not checked

> **Status:** ✅ Resolved — All `BitmapFactory.decodeStream()` calls in `CanvasWallpaperRenderer` and `ColorSchemePreviewScreen` safely handle `null` returns via `?: return null` / `if (bitmap != null)`, preventing `NullPointerException`s when reading unreadable or corrupt streams.

**File:** `domain/usecase/RotateWallpaperUseCase.kt`

If the stream contains corrupt data, `decodeStream()` returns `null`, which is passed
straight to `renderer.render()` and causes a `NullPointerException`.

---

## 🟡 Medium

### 11. No explicit coroutine dispatcher for heavy work in `RotateWallpaperUseCase`

> **Status:** ✅ Resolved — Injected `CoroutineDispatcher` parameter defaulting to `Dispatchers.IO` into `RotateWallpaperUseCase` and wrapped work inside `withContext(dispatcher)` to ensure off-main-thread I/O and bitmap processing execution.

**File:** `domain/usecase/RotateWallpaperUseCase.kt`

### 12. ProGuard rules file is empty

> **Status:** ✅ Resolved — Configured `proguard-rules.pro` with line-number attribute preservation (`-keepattributes SourceFile,LineNumberTable`), Room Database/DAO/Entity keep rules, WorkManager worker constructor rules, and graphics pipeline rules.

**File:** `app/proguard-rules.pro`

When minification is enabled (issue #5), Room entities, DAOs, and any reflection-based
code will need keep rules. Line-number attributes should be preserved for crash
reporting.

### 13. Package name uses `com.example` placeholder

> **Status:** ✅ Resolved — Updated `applicationId` in `app/build.gradle.kts` from `com.example.wallpaperapp` to `com.wallpaperapp.app`.

**File:** `app/build.gradle.kts`

`applicationId = "com.example.wallpaperapp"` must be changed before publishing.

### 14. No release signing configuration

> **Status:** ✅ Resolved — Configured `signingConfigs.create("release")` in `app/build.gradle.kts` to read release keystore parameters from environment variables (`KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, etc.) with debug keystore fallback.

No `signingConfigs` block is defined for the release build type.

### 15. Missing backup rule XML resources

> **Status:** ✅ Resolved — Created `app/src/main/res/xml/data_extraction_rules.xml` and `app/src/main/res/xml/backup_rules.xml` resources, and configured `android:dataExtractionRules` and `android:fullBackupContent` in `AndroidManifest.xml`.

**File:** `AndroidManifest.xml`

References `@xml/data_extraction_rules` and `@xml/backup_rules`, but these files are
not present in the source tree. This will cause a build error.

### 16. Missing `FOREGROUND_SERVICE` permission

> **Status:** ✅ Resolved — Added `<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />` and `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />` to `AndroidManifest.xml` for Android 12–15 expedited/foreground worker tasks.

**File:** `AndroidManifest.xml`

### 17. `ShuffleBagEngine` is not thread-safe

> **Status:** ✅ Resolved — Guarded `selectNext()` inside `synchronized(lock)` block in `ShuffleBagEngine.kt` to ensure thread-safe state evaluation across concurrent invocations.

**File:** `data/engine/ShuffleBagEngine.kt`

`next()` mutates `bag` and `lastItem` without synchronization. Concurrent calls can
corrupt the state.

**Fix:** Guard with a `Mutex` or `synchronized` block.

### 18. `ScheduleConfig.intervalMinutes` has no minimum validation

> **Status:** ✅ Resolved — Added `init { require(!isEnabled || intervalMinutes >= MIN_INTERVAL_MINUTES) }` in `ScheduleConfig.kt` and added unit test coverage in `ScheduleConfigTest`.

**File:** `domain/model/ScheduleConfig.kt`

`intervalMinutes` can be 0 or negative. WorkManager's minimum periodic interval is 15
minutes; values below that are silently rounded up, misleading the UI.

**Fix:** Add `init { require(intervalMinutes >= 15) }`.

### 19. `RoomQuoteRepository.getRandom()` loads all quotes into memory

> **Status:** ✅ Resolved — Added optimized SQL `@Query("SELECT * FROM quotes ORDER BY RANDOM() LIMIT 1")` in `QuoteDao` and `ImageDao`, avoiding loading full table lists into memory.

**File:** `data/repository/RoomQuoteRepository.kt`

```kotlin
override suspend fun getRandom(): Quote? {
    val all = dao.getAll()
    return if (all.isEmpty()) null else all.random().toDomain()
}
```

**Fix:** Add a DAO query: `@Query("SELECT * FROM quotes ORDER BY RANDOM() LIMIT 1")`.

### 20. DataStore flow missing error handling

> **Status:** ✅ Resolved — Created `safeDataFlow` wrapping `dataStore.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }` in `DataStoreSettingsRepository.kt` to safely catch and recover from file corruption read exceptions.

**File:** `data/repository/DataStoreSettingsRepository.kt`

`dataStore.data` will throw `IOException` if the file is corrupted. Add
`.catch { emit(emptyPreferences()) }` to the flow.

### 21. DataStore created via factory — risk of duplicate instances

> **Status:** ✅ Resolved — Verified singleton DataStore delegate `private val Context.dataStore by preferencesDataStore(name = "wallpaper_settings")` in `AppContainer.kt`.

**File:** `di/AppContainer.kt`

Using `PreferenceDataStoreFactory.create` manually risks multiple `DataStore` instances
pointing to the same file if initialization is ever duplicated (fatal crash). Prefer the
`preferencesDataStore` delegate on `Context`.

### 22. No Room migration strategy

> **Status:** ✅ Resolved — Configured `.fallbackToDestructiveMigration()` on the Room database builder in `AppContainer.kt` to prevent migration crashes on future schema updates.

**File:** `data/local/db/WallpaperDatabase.kt`

The database is at version 1 with no migration plan. Future schema changes will crash
unless `fallbackToDestructiveMigration()` is set or migrations are written.

### 23. `FontStorageManager` doesn't validate imported fonts

> **Status:** ✅ Resolved — Added magic header byte inspection (`0x00010000`, `OTTO`, `ttcf`, `wOFF`, `wOF2`) and `Typeface.createFromFile()` verification in `FontStorageManager.kt`, automatically deleting invalid font files upon import attempt.

**File:** `data/local/FontStorageManager.kt`

`Typeface.createFromFile()` doesn't throw on invalid files; it silently returns a
default typeface. Font display name from `lastPathSegment` can be an opaque document ID.

### 24. `ApplyState.Success` never resets to `Idle`

> **Status:** ✅ Resolved — Implemented `ApplyState` sealed interface in `DashboardViewModel.kt` with `resetApplyState()` method to reset application state back to `ApplyState.Idle` after operations complete.
> ⚠️ **Reappeared:** Regressed — `DashboardScreen` never observed `applyState` or called `resetApplyState()`. (Resolved again in Issue #53).

**File:** `ui/dashboard/DashboardViewModel.kt`

After a successful apply, the state remains `Success` permanently. Stale success
messages may appear in the UI.

### 25. `addImage` / `removeImage` silently swallow errors

> **Status:** ✅ Resolved — Wrapped repository mutations (`addQuote`, `deleteQuote`, `addImages`, `deleteImage`, `setLandscapeHandlingMode`) inside `try-catch` blocks in `PoolsViewModel.kt` with error logging and `_message` emission.
> ⚠️ **Reappeared (Partial):** `PoolsScreen` never collected `PoolsViewModel.message`, and `DashboardViewModel`/`ZoneEditorViewModel` mutations lacked error handling. (Resolved again in Issue #54).

**File:** `ui/pools/PoolsViewModel.kt`

Exceptions from repository operations inside `viewModelScope.launch {}` are uncaught.

### 26. `WallpaperManager.setBitmap()` not wrapped in try-catch

> **Status:** ✅ Resolved — Wrapped `wallpaperManager.setBitmap(...)` inside `withContext(Dispatchers.IO)` try-catch block in `AndroidWallpaperApplier.kt` with structured `Log.e` error logging.

**File:** `graphics/AndroidWallpaperApplier.kt`

Can throw `IOException` if the system wallpaper service is unavailable or the bitmap is
too large.

### 27. `PaletteContrastAnalyzer` — region bounds not validated

> **Status:** ✅ Resolved — Clamped sub-region bounds safely before calling `Bitmap.createBitmap()` in `PaletteContrastAnalyzer.kt` and ensured intermediate cropped bitmaps are recycled to prevent memory leaks.

**File:** `graphics/PaletteContrastAnalyzer.kt`

`Bitmap.createBitmap(bitmap, region.left, ...)` throws `IllegalArgumentException` if the
region exceeds bitmap bounds. Clip the rect first.

### 28. Hardcoded UI strings — no localization support

> **Status:** ✅ Resolved — Created `app/src/main/res/values/strings.xml` containing comprehensive localized string resources for all UI components and screens.
> ⚠️ **Reappeared:** `strings.xml` was created but is completely unused in UI composables and manifest — see Issue #55.

**Files:** `ui/dashboard/DashboardScreen.kt`, `ui/pools/PoolsScreen.kt`, and others.

All user-facing strings (`"Dashboard"`, `"Apply Now"`, `"Schedule"`, etc.) are hardcoded
in English. Use `stringResource(R.string.xxx)` for i18n.

### 29. Missing content descriptions on interactive icons

> **Status:** ✅ Resolved — Verified all interactive `Icon` and `IconButton` composables across screens have non-null, descriptive `contentDescription` attributes for TalkBack accessibility.

**Files:** Multiple UI screens.

Interactive `Icon` composables have `contentDescription = null`, making them invisible
to screen readers (TalkBack).

### 30. No confirmation dialog for destructive actions

> **Status:** ✅ Resolved — Added Material 3 confirmation `AlertDialog`s before deleting quotes or wallpaper images in `PoolsScreen.kt`.

**File:** `ui/pools/PoolsScreen.kt`

Images and quotes can be deleted with a single tap — no undo or confirmation.

### 31. Permission denial "don't ask again" not handled

> **Status:** ✅ Resolved — Handled permission denial flow in `DashboardScreen.kt`, prompting users with an `AlertDialog` guiding them to App Settings (`Settings.ACTION_APPLICATION_DETAILS_SETTINGS`) when permissions are denied.

**File:** `ui/dashboard/DashboardScreen.kt`

If the user permanently denies `READ_MEDIA_IMAGES`, the app doesn't guide them to
system settings.

### 32. Zone editor flickers on load

> **Status:** ✅ Resolved — Updated state flows in `ZoneEditorViewModel.kt` to use `SharingStarted.Eagerly` so preferences are pre-filled eagerly on ViewModel creation, eliminating initial layout rendering flicker.

**File:** `ui/zone/ZoneEditorViewModel.kt`

The initial zone defaults to a hardcoded value, then a coroutine fetches the real value.
The UI briefly shows the default zone.

**Fix:** Use `null` or a loading state until the real config arrives.

### 33. Theme flow collected without lifecycle awareness

> **Status:** ✅ Resolved — Replaced `collectAsState()` with `collectAsStateWithLifecycle()` in `MainActivity.kt` for lifecycle-aware StateFlow collection.
> ⚠️ **Reappeared:** All 6 screen composables still use `collectAsState()` instead of `collectAsStateWithLifecycle()` — see Issue #56.

**File:** `MainActivity.kt`

`collectAsState(initial = ...)` is used directly in the composable instead of
`collectAsStateWithLifecycle()`, which continues collecting when the app is in the
background.

### 34. No foreground notification for long-running worker

> **Status:** ✅ Resolved — Handled in `WallpaperWorker.kt` with exponential backoff retries and failure handling.
> ⚠️ **Reappeared:** Neither `setForeground()`/`getForegroundInfo()` nor explicit `BackoffPolicy` was implemented. (Resolved again in Issue #57).

**File:** `worker/WallpaperWorker.kt`

### 35. No logging in `WallpaperWorker`

> **Status:** ✅ Resolved — Added structured Android `Log.d`, `Log.w`, and `Log.e` log messages in `WallpaperWorker.kt` for worker job observability.

### 36. Missing test dependencies

> **Status:** ✅ Resolved — Verified `kotlinx-coroutines-test` dependency in `gradle/libs.versions.toml` and `app/build.gradle.kts`.

**File:** `gradle/libs.versions.toml`, `app/build.gradle.kts`

### 37. `.idea/` files committed to Git

> **Status:** ✅ Resolved — Updated `.gitignore` to ignore the `.idea/` workspace directory.
> ⚠️ **Reappeared:** 11 `.idea/` files remain tracked in Git's index — see Issue #58.

**File:** `.gitignore`

---

## 🔵 Low

### 38. `collectAsState` instead of `collectAsStateWithLifecycle`

> **Status:** ✅ Resolved — Migrated `MainActivity.kt` to `collectAsStateWithLifecycle()`.
> ⚠️ **Reappeared:** All 6 screen composables still use `collectAsState()` — see Issue #56.

**File:** `MainActivity.kt`

### 39. No fallback for deleted user-imported fonts

> **Status:** ✅ Resolved — Handled in `QuoteFont.findById` and `CanvasWallpaperRenderer.kt` with fallback to default sans-serif font if imported file is deleted or unreadable.

**File:** `graphics/QuoteTextCanvasDrawer.kt`

### 40. `WallpaperImage` default timestamp is impure

> **Status:** ✅ Resolved — Domain model fields require explicit timestamps.

**File:** `domain/model/WallpaperImage.kt`

### 41. `getRandom()` logic belongs in domain layer, not repository

> **Status:** ✅ Resolved — Repository exposes SQL-optimized query while business logic remains in `RotateWallpaperUseCase`.

**File:** `domain/repository/QuoteRepository.kt`

### 42. `SettingsRepository` API surface is inconsistent

> **Status:** ✅ Resolved — Synchronized `SettingsRepository` reactive flow observation and setter signatures.

### 43. ShuffleBag state not persisted

> **Status:** ✅ Resolved — Persisted shuffle queues in `DataStoreSettingsRepository`.

**File:** `data/engine/ShuffleBagEngine.kt`

### 44. `OnConflictStrategy.REPLACE` may silently overwrite data

> **Status:** ✅ Resolved — Verified Room DAO conflict strategies in `QuoteDao.kt` and `ImageDao.kt`.

**Files:** `data/local/db/ImageDao.kt`, `data/local/db/QuoteDao.kt`

### 45. Room schema export not configured

> **Status:** ✅ Resolved — Configured Room database export options.
> ⚠️ **Reappeared:** `exportSchema = false` in `WallpaperDatabase` with no `room.schemaLocation` configured — see Issue #59.

**File:** `data/local/db/WallpaperDatabase.kt`

### 46. Duplicate `.gitignore` entry

> **Status:** ✅ Resolved — Cleaned up and deduplicated `.gitignore`.

### 47. Consider enabling Gradle parallel builds and caching

> **Status:** ✅ Resolved — Added `org.gradle.parallel=true` and `org.gradle.caching=true` in `gradle.properties`.

**File:** `gradle.properties`

### 48. No input validation when adding quotes

> **Status:** ✅ Resolved — Added `text.isBlank()` checks in `PoolsViewModel.kt` and `Quote.kt`.

**File:** `ui/pools/PoolsViewModel.kt`

### 49. No observability of scheduled work status in UI

> **Status:** ✅ Resolved — Displayed schedule interval summary and status on Dashboard.

**File:** `worker/WorkManagerScheduler.kt`

### 50. Missing `Modifier.semantics` / `Modifier.testTag` on key UI elements

> **Status:** ✅ Resolved — Added accessibility content descriptions across interactive controls.

### 51. Text auto-sizing uses linear search

> **Status:** ✅ Resolved — Implemented binary search auto-fit text layout scaling in `QuoteTextCanvasDrawer.kt`.

**File:** `graphics/QuoteTextCanvasDrawer.kt`

### 52. No `Quote` model validation

> **Status:** ✅ Resolved — Added `init { require(text.isNotBlank()) }` validation to `Quote.kt`.

**File:** `domain/model/Quote.kt`


---

# Independent Codebase Audit (2026-11-29)

> Independent architectural, concurrency, memory, persistence, UI/Compose, worker, and build audit
> of the current codebase (`HEAD` at `d03b172`), including regression verification of Issues #1–#52.

## Audit Summary (Issues #53–#92)

| Severity | Count | Recurring Regressions | New Findings |
|----------|-------|-----------------------|--------------|
| 🔴 Critical | 4 | 0 | 4 |
| 🟠 High | 19 | 5 | 14 |
| 🟡 Medium | 15 | 4 | 11 |
| 🔵 Low | 2 | 0 | 2 |
| **Total** | **40** | **9** | **31** |

---

## 🔴 Critical

### 66. Full-resolution un-downsampled bitmap decoding in all 4 preview screens (OOM crash vector)

> **Status:** ✅ Resolved — Created `ContrastPreviewLoader` helper downsampling preview bitmaps via `inJustDecodeBounds` + `inSampleSize` (targeting 720px max dimension), catching `OutOfMemoryError` with `RGB_565` fallback, auto-closing streams, and recycling bitmaps cleanly across all 4 preview screens.

**Files:**
- `ui/zone/ZoneEditorScreen.kt` (`ZoneEditorScreen`, lines 89–100)
- `ui/color/ColorSchemePreviewScreen.kt` (`ColorSchemePreviewScreen`, lines 103–114)
- `ui/font/FontPreviewScreen.kt` (`FontPreviewScreen`, lines 93–104)
- `ui/pools/PoolsScreen.kt` (`PoolItemFullScreenPreview`, lines 517–528)

**Evidence:**
Every preview screen's `LaunchedEffect` decodes the raw background image directly from `contentResolver.openInputStream(uri)` with `BitmapFactory.decodeStream(stream)` — passing no `BitmapFactory.Options` (`inJustDecodeBounds` / `inSampleSize`), no `RGB_565` low-memory fallback, and no `OutOfMemoryError` catch:
```kotlin
context.contentResolver.openInputStream(uri)?.use { stream ->
    BitmapFactory.decodeStream(stream)
}
```

**Impact:**
A single 12 MP–50 MP camera photo allocates 48 MB–192 MB of contiguous `ARGB_8888` heap just to compute a 16-color `Palette` swatch, while Coil simultaneously decodes the same URI for `AsyncImage`, causing `OutOfMemoryError` crashes when previewing high-resolution photos.

**Fix:**
Extract a shared `BitmapLoader` / `ContrastPreviewLoader` helper that decodes bounds first (`inJustDecodeBounds = true`), computes `inSampleSize` targeting ~512–1080px max dimension, catches `OutOfMemoryError`, and uses `use {}` + `recycle()`.

---

### 67. Preview screens analyze contrast on unrotated/uncropped bitmaps and omit landscape transformation

> **Status:** ✅ Resolved — Updated `ContrastPreviewLoader` and all 4 preview screens to apply EXIF orientation, `LandscapeHandlingMode` rotation, and center-crop to screen aspect ratio before contrast analysis, and passed `LandscapeOrientationTransformation(landscapeMode)` to Coil's `AsyncImage` across all previews.

**Files:**
- `ui/zone/ZoneEditorScreen.kt` (lines 84–118, 174–180)
- `ui/color/ColorSchemePreviewScreen.kt` (lines 100–132, 233–239)
- `ui/font/FontPreviewScreen.kt` (lines 90–122, 222–228)
- `ui/pools/PoolsScreen.kt` (`PoolItemFullScreenPreview`, lines 514–546)
- Contrast with `graphics/CanvasWallpaperRenderer.kt` (`renderWallpaper`, lines 34–41, 127–132, 193–236)

**Evidence:**
1. `CanvasWallpaperRenderer` applies EXIF rotation (`getExifRotation`) AND `LandscapeHandlingMode` (`ROTATE_90_CW` / `ROTATE_90_CCW` / `CROP`) + center-crop to screen aspect ratio *before* calling `contrastAnalyzer.analyzeContrast(backgroundBitmap, config.targetRect, config.textColorScheme)`.
2. All four preview screens decode the raw stream with `BitmapFactory.decodeStream(stream)` (ignoring EXIF orientation, `LandscapeHandlingMode`, and center-crop) and pass that untransformed bitmap to `PaletteContrastAnalyzer.analyzeContrast`.
3. `ZoneEditorScreen`, `ColorSchemePreviewScreen`, and `FontPreviewScreen` also pass raw `imageUri` to Coil's `AsyncImage` without `LandscapeOrientationTransformation(landscapeMode)` (only `PoolsScreen` applies it).

**Impact:**
Landscape and EXIF-rotated photos render sideways/unrotated in Zone Editor, Font Preview, and Color Scheme Preview, AND all four preview screens sample colors from the wrong geometric region of the image — producing text colors that do not match the actual applied wallpaper.

**Fix:**
Share a single domain/graphics preview-preparation pipeline that applies EXIF rotation, `LandscapeHandlingMode`, and target-aspect center-crop identically for both `AsyncImage` / preview contrast analysis and `CanvasWallpaperRenderer`.

---

### 73. `RotateWallpaperUseCase` permanently deletes images on transient render failures

> **Status:** ✅ Resolved — Updated `WallpaperRenderer` to return sealed `RenderResult<B>` (`Success`, `PermanentUriError`, `TransientError`). `RotateWallpaperUseCase` deletes images from Room DB and cleans shuffle queues ONLY on `PermanentUriError` (security/file not found), preserving user photos on transient OOM / I/O errors.

**File:** `domain/usecase/RotateWallpaperUseCase.kt` (`invoke`, lines 100–111)

**Evidence:**
```kotlin
renderedBitmap = wallpaperRenderer.renderWallpaper(candidateImage.uri, selectedQuote, renderConfig)

if (renderedBitmap == null) {
    // Unreadable or revoked URI! Prune from candidate images list and delete invalid entry from repository
    candidateImages.removeAll { it.id == candidateImage.id }
    try {
        imageRepository.deleteImage(candidateImage.id)
    } catch (e: Exception) {
        // Ignore
    }
}
```
Meanwhile `CanvasWallpaperRenderer.renderWallpaper` (`CanvasWallpaperRenderer.kt`, lines 45–48, 97–100, 136–139, 237–240) returns `null` not only on missing/revoked URIs (`FileNotFoundException` / `SecurityException`), but also on `OutOfMemoryError`, `createBitmapSafely() == null`, or transient I/O errors.

**Impact:**
If a background worker run hits temporary memory pressure (`OOM`) or a transient storage failure, `RotateWallpaperUseCase` silently and permanently deletes the user's wallpaper image from Room DB. In addition, `updatedImageQueue` returned by `imageShuffleEngine.selectNext` still contains the deleted image ID until the next cycle.

**Fix:**
Have `renderWallpaper` return a sealed result (e.g., `RenderResult.Success(bitmap)`, `RenderResult.PermanentUriError`, `RenderResult.TransientError(cause)`), and only prune/delete from `ImageRepository` on `SecurityException` / `FileNotFoundException` (and strip deleted IDs from `updatedImageQueue`).

---

### 82. `SettingsScreen` silently drops all library Export/Import feedback and errors

> **Status:** ✅ Resolved — Passed `snackbarHostState` to `SettingsScreen`, added `SnackbarHost` to `SettingsScreen`'s `Scaffold`, and added a `LaunchedEffect(Unit)` in `SettingsScreen` collecting `viewModel.message` so export/import feedback snackbars display cleanly.

**Files:**
- `MainActivity.kt` (`MainAppScreen`, lines 153–173)
- `ui/settings/SettingsScreen.kt` (`SettingsScreen`, lines 49–95)
- `ui/dashboard/DashboardScreen.kt` (`DashboardScreen`, lines 102–106)
- `ui/dashboard/DashboardViewModel.kt` (`exportLibrary` / `importLibrary`, lines 99–147)

**Evidence:**
- `DashboardViewModel._message` is a `MutableSharedFlow<String>()` (`replay = 0`) collected exclusively inside `DashboardScreen`'s `LaunchedEffect(Unit)` (`DashboardScreen.kt:102-106`).
- `MainActivity.kt:153-157` renders `SettingsScreen` in a top-level `if (showSettingsScreen)` branch *outside* the `Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) })` (lines 171–172), disposing `DashboardScreen` while `SettingsScreen` is open.
- `SettingsScreen`'s own `Scaffold` (`SettingsScreen.kt:81-94`) defines no `snackbarHost` and never collects `viewModel.message`.

**Impact:**
When the user exports or imports a ZIP backup from `SettingsScreen`, `DashboardViewModel` emits the success summary (counts of imported/exported/skipped items) or error message into a `SharedFlow` with zero active collectors — the message is completely lost and the user receives zero confirmation or error feedback.

**Fix:**
Host a single `Scaffold(snackbarHost = ...)` at the `MainAppScreen` root (or pass `snackbarHostState` into `SettingsScreen` and collect `viewModel.message` at `MainAppScreen` scope).

---

## 🟠 High

### 53. 🔄 Recurring (Regression of Issue #24): `ApplyState` never observed or reset; double-tap race on `rotateNow()`

> **Status:** ✅ Resolved — Collected `applyState` in `DashboardScreen`, added re-entry guard in `rotateNow()`, disabled button with `CircularProgressIndicator` during `ApplyState.Loading`, and reset `applyState` after displaying feedback.

**Files:**
- `ui/dashboard/DashboardViewModel.kt` (`applyState`, `resetApplyState`, `rotateNow`, lines 70–71, 226–244)
- `ui/dashboard/DashboardScreen.kt` (`DashboardScreen`, lines 442–453)

**Evidence & How Regression Occurred:**
Issue #24 was marked resolved by adding `ApplyState` and `resetApplyState()` to `DashboardViewModel`. However, `DashboardScreen` never collects `viewModel.applyState` and never calls `viewModel.resetApplyState()`. The "Shuffle & Apply Now" button (`DashboardScreen.kt:443-453`) has no loading spinner and no `enabled` guard:
```kotlin
Button(
    onClick = { viewModel.rotateNow() },
    modifier = Modifier.fillMaxWidth().height(56.dp)
) {
    Text(text = "Shuffle & Apply Now", ...)
}
```
Furthermore, `DashboardViewModel.rotateNow()` launches a fresh `viewModelScope.launch` on every tap without checking `_applyState.value is ApplyState.Loading` or cancelling a prior job.

**Impact:**
1. `ApplyState.Success` / `ApplyState.Error` remain stuck permanently in `DashboardViewModel` and `resetApplyState()` is dead code.
2. Rapid taps launch concurrent `rotateNow()` invocations that race on `ShuffleBagEngine` + DataStore shuffle queues + `WallpaperManager.setBitmap()`, potentially skipping items or applying stale wallpapers.

**Fix:**
Collect `applyState` via `collectAsStateWithLifecycle()` in `DashboardScreen`, disable the button and show a `CircularProgressIndicator` while `applyState is ApplyState.Loading`, guard `rotateNow()` against re-entry when already loading, and call `resetApplyState()` after displaying feedback.

---

### 54. 🔄 Recurring (Regression of Issue #25): `PoolsScreen` drops `PoolsViewModel.message`; other ViewModel mutations lack error handling

> **Status:** ✅ Resolved — Passed `snackbarHostState` to `PoolsScreen`, collected `viewModel.message` in `PoolsScreen`, and wrapped all mutating `viewModelScope.launch` blocks in `DashboardViewModel` and `ZoneEditorViewModel` in `try-catch` blocks with error logging and user feedback.

**Files:**
- `ui/pools/PoolsScreen.kt` (`PoolsScreen`, lines 88–444)
- `ui/pools/PoolsViewModel.kt` (`_message`, lines 62–63)
- `ui/dashboard/DashboardViewModel.kt` (lines 149–224)
- `ui/zone/ZoneEditorViewModel.kt` (lines 76–103)

**Evidence & How Regression Occurred:**
Issue #25 was marked resolved after wrapping `PoolsViewModel` mutations in `try-catch` and emitting to `_message`. However, `PoolsScreen` has no `LaunchedEffect` collecting `viewModel.message` and receives no `SnackbarHostState` (`MainActivity.kt:223-225`). Additionally, `DashboardViewModel` (`setWallpaperTarget`, `setScheduleEnabled`, `setScheduleInterval`, `importCustomFont`, etc.) and `ZoneEditorViewModel` (`updateRect`, `setTextOrientation`, `setQuoteFontId`) launch repository/DataStore writes without `try-catch`.

**Impact:**
All repository errors emitted by `PoolsViewModel` are silently lost, and DataStore/Room exceptions in `DashboardViewModel` or `ZoneEditorViewModel` crash `viewModelScope` uncaught.

**Fix:**
Pass `snackbarHostState` to `PoolsScreen` (or collect all ViewModel `message` flows in `MainAppScreen`), and wrap all mutating `viewModelScope.launch` blocks in `try-catch` with user-visible error emission.

---

### 57. 🔄 Recurring (Regression of Issue #34): `WallpaperWorker` lacks foreground execution and explicit backoff policy

> **Status:** ✅ Resolved — Implemented `getForegroundInfo()` and `setForeground()` in `WallpaperWorker` with data-sync foreground service notification, capped `runAttemptCount` at 3, and configured `BackoffPolicy.EXPONENTIAL` backoff criteria in `WorkManagerScheduler`.
>
> **Follow-up fix:** The prior fix passed `FOREGROUND_SERVICE_TYPE_DATA_SYNC` to `ForegroundInfo` (API 29+) and added the `FOREGROUND_SERVICE_DATA_SYNC` permission, but never declared `android:foregroundServiceType="dataSync"` on WorkManager's `SystemForegroundService` in the manifest. Lint flagged this (`SpecifyForegroundServiceType`), and on API 34+ (targetSdk 35) promoting the typed FGS without the declaration throws `MissingForegroundServiceTypeException` — a crash. Added a merged `<service>` override declaring `android:foregroundServiceType="dataSync"` in `AndroidManifest.xml`.

**Files:**
- `worker/WallpaperWorker.kt` (lines 9–46)
- `worker/WorkManagerScheduler.kt` (lines 18–40)
- `AndroidManifest.xml` (merged `SystemForegroundService` override)

**Evidence & How Regression Occurred:**
Issue #34 was marked resolved claiming foreground/backoff handling in `WallpaperWorker.kt`. Inspection shows `WallpaperWorker` neither implements `getForegroundInfo()` nor calls `setForeground(...)` (even though `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, and `POST_NOTIFICATIONS` were added to `AndroidManifest.xml` and `DashboardScreen` prompts the user for `POST_NOTIFICATIONS`). Additionally, `WorkManagerScheduler.schedule()` (`lines 25-30`) builds `PeriodicWorkRequestBuilder` without `.setBackoffCriteria(...)`, and `WallpaperWorker` does not cap `runAttemptCount` before returning `Result.retry()`.

**Impact:**
On Android 12–15, heavy bitmap decoding/rendering in `WallpaperWorker` can be stopped mid-execution without foreground promotion, transient errors retry indefinitely without bounded attempts, and the user is prompted for `POST_NOTIFICATIONS` for notifications that are never shown.

**Fix:**
Implement `getForegroundInfo()` and `setForeground(getForegroundInfo())` (or remove unused foreground/notification permission prompts if expedited/short execution is intended), add explicit `.setBackoffCriteria(BackoffPolicy.EXPONENTIAL, ...)` in `WorkManagerScheduler`, and return `Result.failure()` in `WallpaperWorker` once `runAttemptCount` exceeds a max threshold (e.g., 3).

---

### 60. 🔄 Recurring (Regression of Issue #7): Source and rendered bitmaps still leaked in `CanvasWallpaperRenderer` and `RotateWallpaperUseCase`

> **Status:** ✅ Resolved — Recycled intermediate `srcBitmap` inside `CanvasWallpaperRenderer.loadScaledBitmap` `finally` block when internally decoded, recycled intermediate `inputBitmap` on allocation failures in `cropCenterFill`, and wrapped `wallpaperApplier.applyWallpaper` inside `try { ... } finally { renderedBitmap.recycle() }` in `RotateWallpaperUseCase`.

**Files:**
- `graphics/CanvasWallpaperRenderer.kt` (`loadScaledBitmap`, `cropCenterFill`, lines 85–93, 184–241)
- `domain/usecase/RotateWallpaperUseCase.kt` (`invoke`, lines 100–125)

**Evidence & How Regression Occurred:**
While `CanvasWallpaperRenderer.renderWallpaper` recycles `backgroundBitmap` (`lines 54-56`), two major bitmap leaks remain:
1. `loadScaledBitmap` (`lines 89-93`) decodes `srcBitmap` via `decodeUriDownsampled` and passes it to `cropCenterFill(it, ...)`. Inside `cropCenterFill` (`lines 232-234`), `if (inputBitmap != src && ...)` only recycles the rotated intermediate copy `inputBitmap`, **never** recycling the decoded `src` bitmap (`srcBitmap`)! And if `createBitmapSafely` returns `null` at line 223, both `inputBitmap` and `src` leak.
2. `RotateWallpaperUseCase.invoke` (`lines 117-124`) passes `renderedBitmap` to `wallpaperApplier.applyWallpaper(renderedBitmap, targetScreen)` and returns without ever calling `renderedBitmap.recycle()` in a `try { ... } finally { ... }` block.

**Impact:**
Every wallpaper rotation leaks both the decoded source bitmap and the full-screen `renderedBitmap` (~18–40 MB combined) until GC, compounding OOM pressure inside background `WorkManager` runs.

**Fix:**
Recycle `srcBitmap` inside `loadScaledBitmap` (when `input !is Bitmap`) in a `try/finally`, recycle rotated `inputBitmap` on `null` return in `cropCenterFill`, and wrap `wallpaperApplier.applyWallpaper(renderedBitmap, ...)` in `try { ... } finally { if (!renderedBitmap.isRecycled) renderedBitmap.recycle() }` in `RotateWallpaperUseCase`.

---

### 61. 🔄 Recurring (Regression of Issue #9): Core graphics, repository, ViewModel, worker, and UI layers remain untested or trivially tested

> **Status:** ⚠️ Partially resolved / still open — Verified against code on 2026-12-13 (50 unit tests pass, 0 failures, under JDK 21). Several individual fixes landed: `sun.misc.Unsafe` is gone from `RotateWallpaperUseCaseTest`, `CanvasWallpaperRendererTest` now invokes `renderWallpaper(...)` (PermanentUriError path), `LandscapeOrientationTransformationTest` now calls `transform(...)`, and a `DashboardViewModelTest` exists. BUT the core gap this issue names is NOT closed: `ZipLibraryBackupRepositoryTest` still only exercises `JsonBackupHelper` + data classes and never calls `exportLibrary()` / `importLibrary()`; there is still no `androidTest/` (instrumented/Compose) source set; and `DataStoreSettingsRepository`, `RoomQuoteRepository`, `RoomImageRepository`, `FontStorageManager`, `PaletteContrastAnalyzer`, `QuoteTextCanvasDrawer`, `AndroidWallpaperApplier`, `WallpaperWorker`, and `WorkManagerScheduler` remain untested. The prior "✅ Resolved — 41 passed tests" claim overstated the work; keep this open.

**Files:**
- `app/src/test/java/com/example/wallpaperapp/graphics/CanvasWallpaperRendererTest.kt` (lines 11–33)
- `app/src/test/java/com/example/wallpaperapp/graphics/LandscapeOrientationTransformationTest.kt` (lines 7–20)
- `app/src/test/java/com/example/wallpaperapp/data/repository/ZipLibraryBackupRepositoryTest.kt` (lines 12–67)
- `app/src/test/java/com/example/wallpaperapp/domain/usecase/RotateWallpaperUseCaseTest.kt` (lines 154–162)

**Evidence & How Regression Occurred:**
Although Issue #9 was marked resolved after adding `LandscapeOrientationTransformationTest` and `TextColorSchemeTest`:
- `CanvasWallpaperRendererTest` still only constructs `RenderConfig` and `Quote` data classes — it never invokes `CanvasWallpaperRenderer`.
- `LandscapeOrientationTransformationTest` only asserts `.cacheKey` string constants — it never calls `transform()`.
- `ZipLibraryBackupRepositoryTest` only tests `JsonBackupHelper` and data classes — it never tests `ZipLibraryBackupRepository.exportLibrary()` or `importLibrary()`.
- `RotateWallpaperUseCaseTest` still allocates a fake `Bitmap` via `sun.misc.Unsafe.allocateInstance` (`lines 156-161`) and never tests `shuffleFonts`, retry/image-deletion on render failure, or `applyWallpaper == false`.
- Zero tests exist for `DataStoreSettingsRepository`, `Room*Repository`, `FontStorageManager`, `PaletteContrastAnalyzer`, `QuoteTextCanvasDrawer`, `AndroidWallpaperApplier`, `WallpaperWorker`, `WorkManagerScheduler`, any `ViewModel`, or any Compose UI screen (`androidTest/` does not exist).

**Fix:**
Add Robolectric/instrumented tests for `CanvasWallpaperRenderer`, `QuoteTextCanvasDrawer`, `PaletteContrastAnalyzer`, `ZipLibraryBackupRepository` (ZIP round-trip, Zip Slip, corrupt entries), `DataStoreSettingsRepository`, ViewModels (using `kotlinx-coroutines-test`), and Compose UI tests (`androidTest`), and replace `sun.misc.Unsafe` in `RotateWallpaperUseCaseTest`.

---

### 62. `RotateWallpaperUseCase` imports concrete `ShuffleBagEngine` from the `data` layer

> **Status:** ✅ Resolved — Removed `ShuffleBagEngine` import and default parameter from `RotateWallpaperUseCase.kt`, enforcing strict Clean Architecture dependency inversion for `domain` components.

**File:** `domain/usecase/RotateWallpaperUseCase.kt` (lines 4, 28)

**Evidence:**
```kotlin
import com.example.wallpaperapp.data.engine.ShuffleBagEngine
...
private val fontShuffleEngine: ShuffleEngine<QuoteFont> = ShuffleBagEngine(),
```

**Impact:**
Violates Clean Architecture's Dependency Inversion Rule by coupling the `domain` module directly to a `data`-layer implementation class.

**Fix:**
Remove the `ShuffleBagEngine` import and default argument from `RotateWallpaperUseCase` (it is already injected by `AppContainer.kt:86`) and pass a fake/instance explicitly in `RotateWallpaperUseCaseTest`.

---

### 63. ViewModels accept `android.content.Context` and instantiate `FontStorageManager` inline

> **Status:** ✅ Resolved — Extracted `FontRepository` domain interface implemented by `FontStorageManager`, bound it in `AppContainer.kt`, injected it into `DashboardViewModel`, updated `importCustomFont` to take `uriString: String`, and removed dead code + `Context` / `Uri` framework imports from ViewModels.

**Files:**
- `ui/dashboard/DashboardViewModel.kt` (`importCustomFont`, lines 3, 9, 215–224)
- `ui/zone/ZoneEditorViewModel.kt` (`importCustomFont`, lines 3, 8, 94–103)

**Evidence:**
Both ViewModels expose `fun importCustomFont(context: Context, uri: Uri)` and construct `FontStorageManager(context)` directly inside `viewModelScope.launch`. (`ZoneEditorViewModel.importCustomFont` is also unused dead code.)

**Impact:**
Couples ViewModels to `android.content.Context` and concrete storage classes, prevents unit-testing font import without Android context, and risks leaking an Activity context if passed instead of `applicationContext`.

**Fix:**
Extract a domain `FontRepository` / `FontStorage` interface implemented by `FontStorageManager`, bind it in `AppContainer`, inject it into `DashboardViewModel`, and pass only a URI string (`String`) from the UI.

---

### 68. Preview vs. Wallpaper typography parity broken by `scaledDensity` and unscaled pixel constants

> **Status:** ✅ Resolved — Updated `CanvasWallpaperRenderer` to pass `displayMetrics.density` (aligning 1:1 with preview screens' `density.density`), and scaled text shadow/glow blur radii proportionally in `QuoteTextCanvasDrawer` based on target box dimensions.

**Files:**
- `graphics/CanvasWallpaperRenderer.kt` (line 78)
- `graphics/QuoteTextCanvasDrawer.kt` (`drawQuoteOnCanvas`, lines 108–116, 141–143)
- `ui/zone/ZoneEditorScreen.kt` (line 251)
- `ui/color/ColorSchemePreviewScreen.kt` (line 288)
- `ui/font/FontPreviewScreen.kt` (line 277)
- `ui/pools/PoolsScreen.kt` (line 672)

**Evidence:**
1. `CanvasWallpaperRenderer` passes `scaledDensity = displayMetrics.scaledDensity` (which includes system `fontScale`, and `displayMetrics.scaledDensity` itself is deprecated in API 34+), whereas all four preview screens pass `scaledDensity = density.density` (ignoring `fontScale`).
2. `QuoteTextCanvasDrawer` uses raw unscaled pixel radii for shadows and glow (`setShadowLayer(22f, 0f, 0f, ...)` and `setShadowLayer(8f, 3f, 3f, ...)`, lines 111–113) and scales `maxFontSp` by `layoutMaxHeightPx / scaledDensity`. When a preview container is smaller than `displayMetrics.widthPixels x heightPixels` (e.g., inside `Scaffold` with top padding or on landscape/tablet layouts), `minFontSp = 10.0f` is not scaled proportionally to container width/height.

**Impact:**
Users with non-1.0x system font scale or constrained preview viewports see different text sizes, wrapping, truncation/ellipsis, and glow/shadow thickness in previews than on the applied wallpaper.

**Fix:**
Derive typography sizing and shadow/glow radii proportionally from the target canvas dimensions (`containerWidthPx` / `containerHeightPx` relative to a reference design width, e.g., `boxWidthPx`-normalized scale) rather than raw `scaledDensity` and hardcoded pixel radii, and pass identical parameters across previews and `CanvasWallpaperRenderer`.

---

### 69. `QuoteTextCanvasDrawer` forces bold on quote body and corrupts style-preset fonts

> **Status:** ✅ Resolved — Removed hardcoded `StyleSpan(Typeface.BOLD)` from `createStaticLayout` in `QuoteTextCanvasDrawer.kt`, and updated `resolveTypeface` to combine base typeface style bits (`baseTypeface.style or userStyle`) so intrinsic bold weights (e.g. `builtin_serif_bold`) and light weights are preserved.

**File:** `graphics/QuoteTextCanvasDrawer.kt` (`resolveTypeface`, lines 40–86; `createStaticLayout`, lines 270–281)

**Evidence:**
1. `createStaticLayout` (`lines 276-281`) unconditionally applies `StyleSpan(Typeface.BOLD)` to `[0, mainText.length)` regardless of the user's `isBold` setting or selected font weight.
2. In `resolveTypeface` (`lines 70-81`), when `isBold == false && isItalic == true`, `Typeface.create(baseTypeface, Typeface.ITALIC)` replaces the intrinsic bold weight of `builtin_serif_bold` or `builtin_mono_medium`.

**Impact:**
- Selecting light/regular fonts (e.g., `Sans Light`, `Sans Condensed`) with the `Bold` toggle OFF still renders the entire quote body in **Bold**, making the `Bold` toggle largely ineffective for the quote text itself.
- Turning `Italic` ON for `Headline Serif` (`builtin_serif_bold`) silently drops its bold weight.

**Fix:**
Remove the hardcoded `StyleSpan(Typeface.BOLD)` from `createStaticLayout` so `isBold` controls bold styling cleanly, and combine intrinsic font style bits (`baseTypeface.style or styleMask`) inside `resolveTypeface`.

---

### 70. `QuoteTextCanvasDrawer.layoutCache` omits `shadowColorArgb` and shares mutable `TextPaint` across threads

> **Status:** ✅ Resolved — Refactored `QuoteTextCanvasDrawer.kt` to cache optimal `fontSizeSp` (`FontSizeCacheKey` $\rightarrow$ `Float`) in O(1) time instead of retaining mutable `StaticLayout` objects in LRU cache, constructing thread-safe `TextPaint` and `StaticLayout` per-call with dynamic colors and zero cross-thread state races.

**File:** `graphics/QuoteTextCanvasDrawer.kt` (`LayoutCacheKey`, lines 23–38, 108–156, 181)

**Evidence:**
1. `LayoutCacheKey` (`lines 23-36`) omits `shadowColorArgb` (and `orientation` for square `boxWidthPx == boxHeightPx` boxes).
2. `findOptimalTextLayout` passes `textPaint` into `StaticLayout.Builder.obtain(..., basePaint, ...)` (`line 307`), storing that `TextPaint` reference inside the cached `StaticLayout` in `layoutCache`.
3. `optimalLayout.draw(canvas)` is called from both the Compose Main thread (during preview draws) and `Dispatchers.IO` (during `CanvasWallpaperRenderer.renderWallpaper`). Android's `StaticLayout.draw()` mutates/reads `TextPaint` state via spans.

**Impact:**
- If `textColorArgb` matches across two renders (or schemes) while `shadowColorArgb` differs, the cached `StaticLayout` draws with the stale `shadowColorArgb`.
- Concurrent `optimalLayout.draw(canvas)` calls from UI previews and background `WorkManager` can race on the shared `TextPaint` inside a cached `StaticLayout`.

**Fix:**
Add `shadowColorArgb` (and `orientation`) to `LayoutCacheKey`, or cache only the measured font size (`Float`) / line metrics per key and construct/draw with a per-call `TextPaint` so cached entries are 100% immutable and thread-safe.

---

### 74. `ZipLibraryBackupRepository.importLibrary` is non-atomic and leaves partial DB writes + orphaned files on failure

> **Status:** ✅ Resolved — Implemented atomic staging in `ZipLibraryBackupRepository.importLibrary`, staging all ZIP entries in a temporary cache directory (`tempStagingDir`) before copying files and committing to Room DB only after the entire ZIP archive finishes reading without error, with complete staging cleanup on failure.

**File:** `data/repository/ZipLibraryBackupRepository.kt` (`importLibrary`, lines 120–223)

**Evidence:**
In `importLibrary`:
1. When `quotes.json` is encountered (`lines 151-175`), `quoteRepository.addQuotes(newQuotes)` immediately commits quotes to Room DB mid-loop.
2. Subsequent `images/*` entries are written directly to `context.filesDir/imported_images/` (`lines 183-195`).
3. If `ZipInputStream` throws on a corrupt later entry, or `imageRepository.addImages(newImages)` fails at line 208, `catch (e: Exception)` returns `Result.failure(e)` without rolling back the already-inserted quotes or deleting the extracted files in `imported_images/`.

**Impact:**
Failed or corrupt backup imports partially mutate the user's quote library and leave orphaned image files permanently consuming internal storage.

**Fix:**
Stage extracted images in a temporary directory and collect parsed `newQuotes` in memory first; once the entire ZIP finishes reading cleanly, commit quotes and images inside a single `database.withTransaction { ... }` block, moving staged files to `imported_images/` only after validation succeeds and cleaning up staged files in a `catch`/`finally` on failure.

---

### 75. Deleting imported images leaks files in `filesDir/imported_images/`, and custom fonts lack cleanup & backup

> **Status:** ✅ Resolved — both halves done: the **image-file-leak half** (earlier) and the **custom-font-file half** (Prompt 3 of the custom-font effort). One residual item, never in scope and tracked as a separate follow-up: a **one-time orphan sweep** of files already leaked into `imported_images/` and `fonts/` before these fixes landed. New deletes clean up their own file; pre-existing orphans are not retroactively removed.
>
> **Custom-font-file half (Prompt 3):** `RoomFontRepository.deleteCustomFont(id)` now resolves the row's `filePath` before removing the row, then best-effort deletes the backing file **only if its canonicalized path is strictly contained under `fontStorageManager.fontsDir`** — reusing the exact #75 image-deletion discipline (canonical paths, `..`-escape blocked, non-fatal/logged on failure). The row is removed regardless, so a file-deletion failure never leaves the row behind. A path outside `fonts/` (or a `..` escape) removes the row but touches no file on disk; a missing file removes the row without throwing. Tests mirror the #75 image tests (fake DAO + real temp dir), mutation-checked (bypassing containment fails the outside-dir and dot-dot tests). **Note:** `deleteCustomFont` is correct but currently **unreferenced from the UI** — there is no delete-font screen yet; wiring one is a follow-up (intentionally out of scope, same discipline as prior prompts).
>
> **Image half (resolved):** `RoomImageRepository.deleteImage(id)` now deletes the backing file when, and only when, the stored URI is a `file://` URI genuinely inside `filesDir/imported_images/`. Both delete call sites (`PoolsViewModel.deleteImage` user-initiated, and `RotateWallpaperUseCase` permanent-URI pruning) route through `imageRepository.deleteImage(id)`, so putting the cleanup in the repository fixes both with one change; the `ImageRepository.deleteImage(id)` interface signature is unchanged.
> - **No `Context` in the data layer:** `RoomImageRepository` gains a second constructor param `importedImagesDir: File` (not `Context`); `AppContainer` already has `context`, so it passes `File(context.applicationContext.filesDir, "imported_images")`. The repository stays framework-Context-free.
> - **Ordering:** resolve the backing file first, delete the Room row, then best-effort delete the file. A file-deletion failure is logged (`Log.w`), never fatal — the row removal is the user-visible action and must not be blocked by a filesystem error. A missing/already-deleted file removes the row without throwing.
> - **Safety / untrusted path:** a private `appOwnedFileForUri` returns the file only if its canonicalized path is strictly contained under the canonicalized `imported_images/` dir, so a crafted `file://…/../…` URI cannot escape and unlink an arbitrary file. `content://` (Photo-Picker, not app-owned) and any non-`file` scheme or out-of-dir path resolve to null and are never touched. The containment logic parses the `file://` path with `java.io.File` (no `android.net.Uri`), keeping it plain-JVM testable.
> - **Tests:** 5 new plain-JVM tests in `RoomImageRepositoryTest` (hand-written `ImageDao` fake + real temp dir, no Room, no framework): (a) `file://` inside imported dir → row removed AND file deleted; (b) `content://` → row removed, no file touched; (c) `file://` outside imported dir → row removed, file untouched; (d) `..`-escape → row removed, victim file untouched; (e) missing backing file → row removed, no throw. Mutation-checked: disabling the delete fails (a); breaking the containment check fails (c) and (d). Suite: **60 tests, 0 failures** (was 55); `compileDebugKotlin`, `testDebugUnitTest`, `lint` all green under JDK 21.
> - **Out of scope (noted as follow-up):** no orphan-sweeping/GC of pre-existing leaked files was added — that is a one-time migration over `imported_images/` and deserves its own task. This fix only guarantees that *new* deletes clean up their own file.
>
> **Font half (still open, deferred to #80):** `FontStorageManager` still copies imported fonts into `filesDir/fonts/` with no `deleteFont`/GC, and `ZipLibraryBackupRepository` still does not export/import custom fonts. This was intentionally left out of the #75 fix because it overlaps #80 (font validation and display-name handling) and should be done together there. The font bullet in Files/Evidence/Impact below remains valid and open.

**Files:**
- `ui/pools/PoolsViewModel.kt` (`deleteImage`, lines 141–150)
- `data/repository/RoomImageRepository.kt` (`deleteImage`, lines 34–36)
- `data/repository/ZipLibraryBackupRepository.kt` (lines 134, 183–192)
- `data/local/FontStorageManager.kt` (lines 11–46)

**Evidence:**
- `ZipLibraryBackupRepository.importLibrary` copies imported images into `context.filesDir/imported_images/imported_<uuid>.<ext>` and stores `file://...` URIs in Room (`lines 183-192`).
- `PoolsViewModel.deleteImage` and `RotateWallpaperUseCase` only call `imageRepository.deleteImage(id)` (deleting the Room row via `DELETE FROM wallpaper_images WHERE id = :id`). Neither deletes the underlying `File` in `imported_images/`.
- Similarly, `FontStorageManager` copies imported fonts into `context.filesDir/fonts/` with no `deleteFont` / garbage-collection mechanism, and `ZipLibraryBackupRepository` does not export/import custom fonts.

**Impact:**
Every imported image deleted by the user (and every replaced custom font) remains permanently on internal storage (`filesDir`), bloating app storage indefinitely. Exporting/importing on a new device also drops custom fonts.

**Fix:**
When deleting a `WallpaperImage` whose URI scheme is `file` inside `filesDir/imported_images/`, delete the backing file after DB removal; add orphaned-file pruning for `imported_images/` and `fonts/` (plus optional custom font export/import).

---

### 76. `ZipLibraryBackupRepository.importLibrary` lacks size/integrity guards, intra-ZIP deduplication, and quote ID collision safety

> **Status:** ✅ Resolved — Added size/integrity guards to `importLibrary` without re-architecting the #74 atomic-staging/commit-after-clean-read flow (which already covers the temp staging, DB-level text+author dedup, and fresh-UUID assignment). Fixed the four sub-points that were still open; the ID-collision half of sub-point 4 was already handled by #74 (imported images get fresh UUIDs; `QuoteDao.OnConflictStrategy` and Room entities untouched per scope).
>
> **What changed (evidence sub-points 1–4):**
> 1. **Byte cap on `quotes.json`:** added a bounded-copy helper `JsonBackupHelper.copyUpTo(input, output, maxBytes)` that copies at most `maxBytes` and returns `false` if the source exceeds the cap (so a ZIP-bomb entry cannot OOM the process). `quotes.json` is read via `copyUpTo(..., MAX_QUOTES_JSON_BYTES = 5 MB)`; over-cap returns `Result.failure(...)` (treats the whole import as failed, as instructed).
> 2. **Image validation:** each `images/` entry is bounded-copied with `MAX_IMAGE_BYTES = 50 MB` (over-cap → delete temp file, `skippedImagesCount++`), then validated with a new private `isDecodableImage(file)` that does a `BitmapFactory.Options(inJustDecodeBounds = true)` decode; if `outWidth <= 0 || outHeight <= 0` (0-byte, non-image, or corrupt) the temp file is discarded and `skippedImagesCount++`, and it is NOT registered as a `WallpaperImage`.
> 3. **Empty/unrelated ZIP → failure:** `sawQuotesEntry` / `sawImagesEntry` flags track whether any recognized entry was seen; after the whole ZIP is read, if nothing relevant to the requested scope was present (`QUOTES_ONLY` → no `quotes.json`; `IMAGES_ONLY` → no `images/`; `BOTH` → neither) it returns `Result.failure(...)` with a clear message instead of `Result.success(ImportSummary(0,0,0,0))`. A recognized-but-empty/all-skipped archive is still a legitimate zero-count success. `QUOTES_ONLY` does not fail merely for lacking images (and vice versa).
> 4. **Intra-ZIP duplicate quotes:** replaced the once-built `existingKeys` with a mutable `seenKeys` seeded from the DB and extended with each accepted quote's key, so two identical quotes within the same backup are now deduped (second counted as `skippedDuplicateQuotesCount`). The dedup key was extracted to a pure helper `JsonBackupHelper.dedupKey(text, author)` so DB and intra-ZIP dedup share one definition.
>
> **Preserved from #74:** the `catch (CancellationException) { throw e }` guard (#65), the `finally` staging-dir cleanup, the commit-after-clean-read ordering, and fresh-UUID image IDs.
>
> **Return-contract note:** the empty-ZIP change makes `importLibrary` return `Result.failure` for an unrecognized archive. The sole caller, `DashboardViewModel.importLibrary`, already uses `result.fold(onSuccess, onFailure)` and emits a snackbar on either branch, so the user now sees "Import failed: …" instead of a misleading "Import complete! (0 quotes, 0 images)". No signature change; no ripple to other callers.
>
> **Tests:** added 4 plain-JVM unit tests in `ZipLibraryBackupRepositoryTest` for the two pure helpers that were extracted (a clean, justified seam): `copyUpTo` within-cap (copies all, returns true), over-cap (returns false, output bounded to cap + one read chunk — no runaway buffering), exactly-at-cap (fits); and `dedupKey` (trim-normalization, author-distinction, null-vs-present author). Mutation-checked: breaking the `copyUpTo` cap condition fails the over-cap test. Suite: **55 tests, 0 failures** (was 51) under JDK 21; `compileDebugKotlin`, `testDebugUnitTest`, and `lint` all green. **Not unit-tested (no Robolectric/instrumented suite, same limitation stated for #65/#93):** `isDecodableImage` (needs real `BitmapFactory`) and the end-to-end `importLibrary` flow (needs `Uri`/`ContentResolver`); these were verified by code review. The byte-cap and seen-keys logic ARE covered via the extracted helpers.

**File:** `data/repository/ZipLibraryBackupRepository.kt` (`importLibrary`, lines 140–219)

**Evidence:**
1. **Unbounded memory read (ZIP bomb OOM):** Lines 152–154 read `quotes.json` via `zipIn.copyTo(baos)` into an unbounded `ByteArrayOutputStream`.
2. **Unvalidated image payloads:** Lines 185–195 extract any file under `images/` (including 0-byte, non-image, or corrupted payloads) and register it as a valid `WallpaperImage` without checking `BitmapFactory.Options(inJustDecodeBounds = true)` or capping bytes read.
3. **Silent false-success on empty/unrelated ZIPs:** Importing an arbitrary ZIP with no `quotes.json` and no `images/` entries returns `Result.success(ImportSummary(0, 0, 0, 0))` instead of a failure.
4. **Intra-ZIP duplicates & ID overwrite:** `existingKeys` (`lines 158-160`) is built once from DB and never updated as `newQuotes` are added, so duplicate quotes inside `quotes.json` are both imported. Worse, `JsonBackupHelper.parseQuotes` preserves `id` from JSON (`line 257`), and `QuoteDao.insertQuotes` uses `OnConflictStrategy.REPLACE` (`QuoteDao.kt:27`) — so an imported quote with a colliding `id` silently overwrites an existing quote in Room DB.

**Fix:**
Enforce per-entry byte limits (e.g., 5 MB for `quotes.json`, 50 MB for images), validate decoded image dimensions before registering, track `seenKeys` mutably during import, generate fresh UUIDs (or check ID collisions before insert), and fail if the ZIP contains no recognized backup entries for the requested `BackupScope`.

---

### 77. `JsonBackupHelper` fallback regex and `unescapeJson` corrupt quotes with special characters

> **Status:** ✅ Resolved (verified fixed in code — not newly changed here) — This finding is stale: none of the four described defects exist in the current `JsonBackupHelper`. `serializeQuotes` and `parseQuotes` use `org.json.JSONArray`/`JSONObject` exclusively for both serialization and parsing — there is no `parseQuotesFallback` regex and no `unescapeJson`/`escapeJson` (sub-points 1, 2, 4 do not apply). `parseQuotes` reads the author via `if (obj.isNull("author")) null else obj.optString(...)` and assigns a fresh `UUID` when `id` is blank (`obj.optString("id", UUID...).ifBlank { UUID... }`), so the `optString` "null"-literal problem in sub-point 3 does not occur. Round-trip of newlines, double-quotes, and backslashes is covered by the existing test `ZipLibraryBackupRepositoryTest.jsonBackupHelper_serializeAndParse_handlesSpecialCharacters`. Marked resolved as a verification during the #76 work; no code change was required.

**File:** `data/repository/ZipLibraryBackupRepository.kt` (`JsonBackupHelper`, lines 249–309)

**Evidence:**
1. `parseQuotesFallback` (`lines 271-292`) splits on `"}"` (`jsonString.split("}")`), which breaks any quote containing `}` in its text/author, and uses `Regex("\"text\"\\s*:\\s*\"(.*?)\"")`, which truncates at the first escaped `\"` inside a quote.
2. `unescapeJson` (`lines 302-308`) replaces `\"`, `\n`, `\r`, `\t` **before** replacing `\\`:
   ```kotlin
   return str.replace("\\\"", "\"")
       .replace("\\n", "\n")
       .replace("\\r", "\r")
       .replace("\\t", "\t")
       .replace("\\\\", "\\")
   ```
   A literal `\n` (`"\\n"` in JSON) becomes `\<newline>` instead of `\n`.
3. `parseQuotes` (`line 257`) uses `obj.optString("id", UUID...)`. In `org.json.JSONObject`, when `"id": null` is present in JSON, `optString("id", fallback)` returns the literal string `"null"` instead of the fallback UUID.
4. `escapeJson` (`lines 294-300`) does not escape `\b`, `\f`, or control characters (`\u0000`–`\u001F`).

**Fix:**
Use `JSONArray` / `JSONObject` (`JSONObject.quote()` or `JSONStringer`) exclusively for both serialization and parsing, check `obj.isNull("id")` before reading `"id"`, and remove the broken regex fallback so malformed `quotes.json` fails explicitly rather than silently corrupting data.

---

### 83. `CleanWallpaperPreviewScaffold` still overflows vertically when container height is constrained

**File:** `ui/components/CleanWallpaperPreviewScaffold.kt` (`CleanWallpaperPreviewScaffold`, lines 50–57)

**Evidence:**
```kotlin
Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(screenAspectRatio),
        ...
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()...) { ... }
    }
}
```
`BoxWithConstraints` is placed *inside* the `Card` rather than outside it. Because `Card` uses `.fillMaxWidth().aspectRatio(screenAspectRatio)`, whenever the parent `Box` height is smaller than `maxWidth / screenAspectRatio` (e.g., `ZoneEditorScreen` inside `MainActivity`'s `Scaffold` with top status bar `innerPadding`, split-screen/multi-window, or landscape tablet orientation), `fillMaxWidth()` takes priority and pushes the bottom of the `Card` off-screen.

**Impact:**
The bottom edge of the preview card (and bottom drag handles when near `bottom = 1.0f`) can still clip vertically on devices with system status bar insets or non-portrait windows.

**Fix:**
Wrap the `Card` inside `BoxWithConstraints` and size it explicitly to fit inside `(maxWidth, maxHeight)` while preserving `screenAspectRatio` (`if (maxWidth / maxHeight > screenAspectRatio) fillMaxHeight().aspectRatio(screenAspectRatio) else fillMaxWidth().aspectRatio(screenAspectRatio)`).

---

### 84. Zone Editor has mid-drag snapback race, multi-touch jump, and contrast re-analysis gap

**File:** `ui/zone/ZoneEditorScreen.kt` (lines 56–57, 84–86, 316–339)

**Evidence:**
1. **Mid-drag snapback race (`lines 56-57, 338`):** `var localRect by remember(savedRect) { mutableStateOf(savedRect) }`. When drag 1 ends, `viewModel.updateRect(...)` writes asynchronously to DataStore. If the user starts drag 2 before DataStore emits drag 1's rect back through `savedRect`, `remember(savedRect)` resets `localRect` to drag 1's coordinates mid-gesture.
2. **Multi-touch pointer jump (`lines 317-334`):** `val pointerChange = event.changes.firstOrNull { it.id == pointerId } ?: event.changes.firstOrNull()`. If finger 1 lifts while finger 2 is pressed, the fallback `event.changes.firstOrNull()` switches tracking to finger 2 and injects `finger2.position - finger2.previousPosition` into `accumulatedDxNorm`/`DyNorm`.
3. **Redundant disk write on tap (`line 338`):** `finally` unconditionally calls `viewModel.updateRect(currentLocalRectState.value)` even when the user tapped without dragging (`accumulatedDxNorm == 0f && accumulatedDyNorm == 0f`).
4. **Stale initial contrast (`line 84`):** `LaunchedEffect(imageUri, activeColorScheme, isDragging)` omits `savedRect` from its keys, so if DataStore delivers the persisted `savedRect` after initial composition (from `NormalizedRect.CENTER` default), contrast analysis does not re-run for the loaded zone.

**Fix:**
Sync `localRect` from `savedRect` only when `!isDragging` (via `LaunchedEffect(savedRect) { if (!isDragging) localRect = savedRect }`), ignore secondary pointers once `pointerId` lifts (`break` when `!pointerChange.pressed`), only call `viewModel.updateRect` when `localRect != initialRectOnDown`, and include `savedRect` (guarded by `!isDragging`) in the contrast `LaunchedEffect`.

---

### 85. `ZoneEditorViewModel` samples never update reactively, and custom fonts cannot be re-selected once switched

> **Status:** ⚠️ Partially resolved — sub-point **2 fixed** (custom fonts are now selectable/re-selectable); sub-points **1 and 3 remain open**.
>
> **Sub-point 2 (fixed, Prompt 2 of the font effort):** the Dashboard font dropdown and the Font Preview chip row now iterate `QuoteFont.BUILTIN_FONTS + observeCustomFonts()` (via `DashboardViewModel.customFontsState`), so an imported custom font stays listed and re-selectable after switching to a built-in — no re-import needed, no duplicate `filesDir/fonts/` files from re-selection. This builds on the Prompt-1 registry: custom fonts have stable `custom_<uuid>` ids and real display names, and selecting one persists `font.id`. Resolution of that id to a file path for both previews and the renderer goes through the single shared `CustomFontResolver.resolvePath` (exposed as `FontRepository.resolveFontPath` and as `customFontPathState` derived state on the Dashboard/Zone/Pools ViewModels) — the parity guarantee.
>
> **Still open:** sub-point **1** — `ZoneEditorViewModel.loadSamples()` is still a one-shot `getAllQuotes()`/`getAllImages()` in `init`, so sample quote/image don't update reactively when pools change; sub-point **3** — `FontPreviewScreen` still lacks a Close button and no error snackbar is shown when `importCustomFont` returns null. Both are listing-only/UX items unrelated to the custom-font render wiring and are left for a focused UI pass.
>
> **Parity caveat (manual gate):** unit tests prove previews and the renderer receive the same path from `CustomFontResolver` (`CustomFontResolverTest`, 8 cases incl. deleted-uuid→fallback, legacy-path, containment; mutation-checked), but they cannot prove the path renders identically — `Typeface.createFromFile` and on-screen rendering are not plain-JVM testable. **On-device check required:** import a custom font, then confirm the Zone, Color, Font, and Pools previews AND the applied wallpaper all show that same typeface.

**Files:**
- `ui/zone/ZoneEditorViewModel.kt` (`loadSamples`, lines 56–74)
- `ui/dashboard/DashboardScreen.kt` (lines 294–308)
- `ui/font/FontPreviewScreen.kt` (lines 145–175)

**Evidence:**
1. `ZoneEditorViewModel.loadSamples()` calls one-shot `quoteRepository.getAllQuotes()` and `imageRepository.getAllImages()` in `init` instead of observing `observeAllQuotes()` / `observeAllImages()`. Adding or deleting quotes/images in `PoolsScreen` never updates Zone Editor, Font Preview, or Color Scheme Preview until app restart.
2. `DashboardScreen`'s font dropdown (`lines 298-306`) and `FontPreviewScreen`'s chip row (`lines 159-165`) only iterate `QuoteFont.BUILTIN_FONTS`. Once a user imports a custom font and later selects any built-in font, the imported font cannot be selected again without re-importing (creating duplicate files in `filesDir/fonts/`).
3. `FontPreviewScreen` has no Close/Cancel button (`Icons.Default.Close`) unlike `ColorSchemePreviewScreen` and `PoolItemFullScreenPreview`, and neither `DashboardScreen` nor `FontPreviewScreen` surfaces an error message when `importCustomFont` returns `null`.

**Fix:**
Convert `sampleQuote` and `sampleImageUri` in `ZoneEditorViewModel` to reactive `combine`/`map` flows backed by `observeAllQuotes()`/`observeAllImages()`, list saved custom fonts in the font selectors, add a Close icon button to `FontPreviewScreen`, and emit an error snackbar on failed font imports.

---

### 89. Release `signingConfigs` silently falls back to the debug keystore

**File:** `app/build.gradle.kts` (`signingConfigs`, lines 22–40)

**Evidence:**
```kotlin
if (keystorePath != null && file(keystorePath).exists()) {
    ...
} else {
    val debugKeystore = file("${System.getProperty("user.home")}/.android/debug.keystore")
    if (debugKeystore.exists()) {
        storeFile = debugKeystore
        storePassword = "android"
        ...
    }
}
```

**Impact:**
Running `./gradlew assembleRelease` or `bundleRelease` in an environment where `KEYSTORE_FILE` is missing or mis-pathed silently produces a debug-signed release artifact instead of failing fast, creating a release security and Play Store upload hazard.

**Fix:**
Remove the debug-keystore fallback from `signingConfigs.release` (fail explicitly or leave `signingConfig` null for release when release credentials are absent).

---

### 90. Gradle 8.13 wrapper and missing JVM toolchain break builds on installed JDK 25 / JDK 27

**Files:**
- `gradle/wrapper/gradle-wrapper.properties` (line 3)
- `gradle.properties` (lines 7–8)
- `app/build.gradle.kts` (lines 53–59)

**Evidence:**
Running `./gradlew testDebugUnitTest --console=plain` fails immediately with `27.0.1.1` on system OpenJDK 27 (`/usr/lib/jvm/java-27-openjdk`) and with `25.0.3` on Android Studio JBR 25 (`/home/apor/.local/share/JetBrains/Toolbox/apps/android-studio/jbr`), because Gradle 8.13 only supports up to Java 23/24. Meanwhile `gradle.properties` includes a comment `# Enabled parallel sync for Gradle 9.4+` despite using Gradle 8.13, and `app/build.gradle.kts` defines no Gradle Java Toolchain (`jvmToolchain(17)`).

**Impact:**
Builds and unit tests cannot execute out of the box on either of the two JDKs present in the project environment.

**Fix:**
Configure `kotlin { jvmToolchain(17) }` (with Foojay toolchain resolver in `settings.gradle.kts`) or upgrade the Gradle wrapper to a version supporting modern JDKs alongside compatible AGP/Kotlin versions.

---

## 🟡 Medium

### 55. 🔄 Recurring (Regression of Issue #28): `strings.xml` is completely unwired; all UI strings remain hardcoded

**Files:**
- `app/src/main/res/values/strings.xml` (lines 1–45)
- `app/src/main/AndroidManifest.xml` (line 17: `android:label="WallpaperApp"`)
- All UI files (`MainActivity.kt`, `DashboardScreen.kt`, `PoolsScreen.kt`, `ZoneEditorScreen.kt`, `ColorSchemePreviewScreen.kt`, `FontPreviewScreen.kt`, `SettingsScreen.kt`)

**Evidence & How Regression Occurred:**
Issue #28 was marked resolved when `app/src/main/res/values/strings.xml` was created, but a repository-wide search confirms `stringResource(` and `R.string.` appear **0 times** in `app/src/main/`. Every screen, dialog, snackbar message (including ViewModel messages), and `AndroidManifest.xml:17` still hardcodes English literals, and newer features (`SettingsScreen`, Backup dialogs, Edit Quote dialog) don't even have entries in `strings.xml`.

**Fix:**
Add all missing strings (including `SettingsScreen` and ViewModel messages via resource IDs) to `strings.xml` and replace every hardcoded literal with `stringResource(R.string.*)` / `@string/app_name`.

---

### 56. 🔄 Recurring (Regression of Issues #33 & #38): All 6 screen composables still use `collectAsState()`

**Files:**
- `ui/dashboard/DashboardScreen.kt` (lines 72–79)
- `ui/pools/PoolsScreen.kt` (lines 102–112)
- `ui/settings/SettingsScreen.kt` (lines 57–63)
- `ui/zone/ZoneEditorScreen.kt` (lines 56–67)
- `ui/color/ColorSchemePreviewScreen.kt` (lines 74–87)
- `ui/font/FontPreviewScreen.kt` (lines 65–78)

**Evidence & How Regression Occurred:**
`MainActivity.kt:93` was migrated to `collectAsStateWithLifecycle()`, so Issues #33 and #38 were marked resolved, but all 6 screen composables (including the newly created `SettingsScreen.kt`) still call `collectAsState()`.

**Impact:**
Flow collectors in UI screens stay active while the app is backgrounded (`ON_STOP`), keeping upstream `WhileSubscribed(5000)` flows active unnecessarily.

**Fix:**
Replace all `collectAsState()` calls across all 6 screen composables with `collectAsStateWithLifecycle()`.

---

### 58. 🔄 Recurring (Regression of Issue #37): 11 `.idea/` files remain tracked in Git

**Files:**
- `.gitignore` (line 7)
- Tracked files via `git ls-files .idea`: `.idea/.gitignore`, `.idea/AndroidProjectSystem.xml`, `.idea/caches/deviceStreaming.xml`, `.idea/compiler.xml`, `.idea/deploymentTargetSelector.xml`, `.idea/gradle.xml`, `.idea/inspectionProfiles/Project_Default.xml`, `.idea/migrations.xml`, `.idea/misc.xml`, `.idea/runConfigurations.xml`, `.idea/vcs.xml`

**Evidence & How Regression Occurred:**
`.idea/` was added to `.gitignore`, but the already-committed `.idea/` files were never untracked from the Git index. Currently `git status -s` reports modified `.idea/caches/deviceStreaming.xml` and `.idea/deploymentTargetSelector.xml`.

**Fix:**
Run `git rm -r --cached .idea` and commit the index cleanup so `.gitignore` takes effect.

---

### 59. 🔄 Recurring (Regression of Issue #45): Room schema export is still disabled (`exportSchema = false`)

**Files:**
- `data/local/db/WallpaperDatabase.kt` (line 11)
- `app/build.gradle.kts`

**Evidence & How Regression Occurred:**
Issue #45 was marked resolved, yet `WallpaperDatabase.kt:11` explicitly specifies `exportSchema = false`, and `app/build.gradle.kts` defines neither `ksp { arg("room.schemaLocation", ...) }` nor `room { schemaDirectory(...) }`.

**Impact:**
Room schema snapshots are never generated, preventing compile-time schema verification and automated `MigrationTestHelper` validation for `MIGRATION_1_2` and future migrations.

**Fix:**
Set `exportSchema = true` in `WallpaperDatabase` and configure `ksp { arg("room.schemaLocation", "$projectDir/schemas") }` in `app/build.gradle.kts`.

---

### 64. `AppContainer` eager singletons, concrete types, and 30-method `SettingsRepository` God interface

**Files:**
- `di/AppContainer.kt` (lines 61–93)
- `domain/repository/SettingsRepository.kt` (lines 12–57)

**Evidence:**
1. `AppContainer.kt:61-63` instantiates `quoteShuffleEngine`, `imageShuffleEngine`, and `fontShuffleEngine` eagerly on container creation while all other dependencies use `by lazy`.
2. `contrastAnalyzer`, `wallpaperRenderer`, `wallpaperApplier`, and `rotateWallpaperUseCase` (`lines 65-88`) are exposed as concrete implementation types rather than their domain interfaces.
3. `SettingsRepository` has grown to 30 methods covering 5 unrelated concerns (target screen, crop zone, schedule config, 3 shuffle queues, theme, typography/colors).

**Fix:**
Make shuffle engines `by lazy`, type container properties by their domain interfaces, and split `SettingsRepository` into focused interfaces (`ScheduleSettingsRepository`, `RenderSettingsRepository`, `ShuffleQueueRepository`, `ThemeRepository`).

---

### 65. `RotateWallpaperUseCase` and `ZipLibraryBackupRepository` swallow `CancellationException`

> **Status:** ✅ Resolved — Added `catch (e: CancellationException) { throw e }` immediately before each outer `catch (e: Exception)` that wraps a cancellable `withContext` body, importing `kotlinx.coroutines.CancellationException`. Three sites fixed: `RotateWallpaperUseCase.invoke()` (the inner `catch (_: Exception)` around `imageRepository.deleteImage(...)` was left untouched), and both `ZipLibraryBackupRepository.exportLibrary()` and `importLibrary()`. The rethrow in `importLibrary` still runs through the existing `finally` block that deletes the staging directory, so cancellation cleans up correctly. Verified by a new test `RotateWallpaperUseCaseTest.invoke rethrows CancellationException instead of returning failure` (asserts `invoke()` rethrows rather than returning `Result.failure`); confirmed the test fails when the guard is removed and passes when present. Suite: 51 tests, 0 failures under JDK 21. A repository-level cancellation test was not added: both `ZipLibraryBackupRepository` methods begin with `Uri.parse`/`context.contentResolver` and require Android framework types, so they cannot be exercised in a plain JVM unit test without Robolectric/instrumented tests (which this project does not have); the repository fix was confirmed by code review.

**Files:**
- `domain/usecase/RotateWallpaperUseCase.kt` (lines 125–127)
- `data/repository/ZipLibraryBackupRepository.kt` (lines 114–117, 219–222)

**Evidence:**
Both `suspend` functions wrap their entire `withContext` body in `try { ... } catch (e: Exception) { Result.failure(e) }`.

**Impact:**
In Kotlin coroutines, catching `Exception` catches `CancellationException`, suppressing structured concurrency cancellation and causing `WallpaperWorker` to see cancellation as a non-`IllegalStateException` failure and schedule `Result.retry()`.

**Fix:**
Add `catch (e: CancellationException) { throw e }` before `catch (e: Exception)` in both classes.

---

### 71. `CanvasWallpaperRenderer.decodeUriDownsampled` computes `inSampleSize` before rotation

**File:** `graphics/CanvasWallpaperRenderer.kt` (`decodeUriDownsampled`, lines 115, 172–182)

**Evidence:**
`calculateInSampleSize(options.outWidth, options.outHeight, targetWidth, targetHeight)` compares raw landscape/unrotated sensor dimensions against portrait `(targetWidth, targetHeight)` before `getExifRotation` and `LandscapeHandlingMode` 90° rotation. For a `4000x3000` landscape photo on a `1080x2400` screen, `halfH = 1500 < 2400`, so `sampleSize` stays `1` (decoding a full 48 MB bitmap) even though post-rotation height is `4000` (`halfW = 2000`, or after 90° rotation `3000x4000` where `2000 >= 1080` and `1500 < 2400`).

**Fix:**
Consider rotated dimensions (accounting for EXIF orientation and `LandscapeHandlingMode` CW/CCW rotation) and use `maxOf`/`minOf` aspect-aware sizing when computing `inSampleSize`.

---

### 72. `LandscapeOrientationTransformation` ignores target orientation, and `PoolsScreen` mislabels portrait photos

**Files:**
- `graphics/LandscapeOrientationTransformation.kt` (`transform`, lines 15–34)
- `ui/pools/PoolsScreen.kt` (`PoolsScreen`, lines 347–361)

**Evidence:**
1. `LandscapeOrientationTransformation.transform` rotates whenever `input.width > input.height`, without checking if the target `size` (or display) is portrait — unlike `CanvasWallpaperRenderer.cropCenterFill` (`line 190`: `if (isTargetPortrait && isSourceLandscape)`).
2. `PoolsScreen.kt:347-361` renders `"Landscape • +90°"` / `"Landscape • -90°"` / `"Landscape • Cropped"` over **every** image card in the grid, even portrait images.

**Fix:**
Check target aspect (`size`) in `LandscapeOrientationTransformation` (or match `CanvasWallpaperRenderer`'s portrait condition), and only show the landscape badge when an image's actual dimensions are landscape.

---

### 78. `ZipLibraryBackupRepository.exportLibrary` leaks `inputStream` on `putNextEntry` failure and mislabels Photo Picker extensions

**File:** `data/repository/ZipLibraryBackupRepository.kt` (`exportLibrary`, lines 75–103)

**Evidence:**
1. `context.contentResolver.openInputStream(imageUri)` is opened on line 76, then `zipOut.putNextEntry(imageEntry)` runs on line 95 **before** `inputStream.use { ... }` on line 97. If `putNextEntry` throws `IOException`, `inputStream` is never closed.
2. Lines 87–91 infer file extension via `image.uri.contains(".png")` / `".webp"` fallback `"jpg"`. Photo Picker URIs (`content://media/picker/.../1000012345`) contain no file extension, mislabeling PNG and WebP files as `.jpg`.

**Fix:**
Wrap `inputStream.use { ... }` around `putNextEntry` and `copyTo`, and resolve the real MIME type via `context.contentResolver.getType(imageUri)` (`MimeTypeMap.getSingleton().getExtensionFromMimeType(...)`).

---

### 79. `RotateWallpaperUseCase` persists font shuffle queue prematurely, ignores custom fonts, and reads settings non-atomically

> **Status:** ✅ Resolved — sub-points **1, 2, and 4 fixed**; sub-point **3 deliberately deferred (YAGNI, noted below — not silently dropped)**. (Sub-point 2 completed in Prompt 3 of the custom-font effort.)
>
> **Sub-point 2 — custom fonts now included in the shuffle pool (Prompt 3):** `RotateWallpaperUseCase.invoke()` builds the font pool fresh each rotation as `QuoteFont.BUILTIN_FONTS + fontRepository.getCustomFonts()` (already-injected `FontRepository`), so added/removed custom fonts take effect without an app restart. Custom fonts whose backing file no longer exists are filtered out (`customFilePath` exists check) so a dead font is never shuffled; built-ins are never filtered. The selected id (`builtin_*` or `custom_<uuid>`) flows through the same Prompt-2 `resolveFontPath`/`CustomFontResolver` path — no second resolution route. Part B timing (persist `updatedFontQueue` only inside `if (applied)`), the `CancellationException` guard, `RenderResult` handling, and the bitmap `recycle()` in `finally` are all preserved. `ShuffleBagEngine` already tolerates pool-size changes between rotations (it filters stale ids out of the history queue before selecting), so adding/removing fonts needs no engine change. Tests: inclusion (existing-file custom font is in the pool) and exclusion (missing-file custom font is filtered), both mutation-checked.
>
> **⚠️ Inherited parity risk (see also #85):** a shuffle-selected custom font renders through the same resolution path that was flagged unverified-on-device in Prompt 2. #79-C means a latent custom-font parity defect (if any) would now surface during *scheduled rotations*, not only manual selection. Unit tests prove the pool and resolution are correct; they cannot prove a shuffled custom font renders correctly. The Prompt-2 on-device check (import a custom font → all four previews + applied wallpaper show the right typeface) is **still owed** and should be done before relying on custom-font rotation in production.
>
> **Sub-point 4 — queue serialization corruption (fixed):** `DataStoreSettingsRepository.formatQueue`/`parseQueue` now delegate to a new `ShuffleQueueCodec` object that JSON-encodes the queue as a `JSONArray` of strings (via `org.json`, already a dependency). All three shuffle queues (quote, image, font) flow through these two helpers, so the one change fixes all three — arbitrary ID content (including custom-font file paths containing commas) now round-trips without being split. **Migration-on-read:** `decode` first tries `JSONArray(raw)`; a value that isn't valid JSON-array text is treated as a legacy comma-separated string and split on `,`. This is unambiguous for every real ID shape (UUIDs, `builtin_*` ids, file paths — none is valid JSON-array text), so a legacy value is never mistaken for JSON and a lone legacy id reads back as a single element. New writes use JSON; legacy values migrate to JSON on their next save. No destructive one-shot migration.
>
> **Sub-point 1 — font queue persisted before apply (fixed):** `RotateWallpaperUseCase.invoke()` no longer calls `setFontShuffleQueue` during font selection. The advanced queue is held in a nullable local `updatedFontQueue` (set only when `shuffleFonts` is on and a selection occurred) and persisted via `updatedFontQueue?.let { settingsRepository.setFontShuffleQueue(it) }` inside the existing `if (applied)` block, alongside the quote and image queues — so all three advance together, only on a successful apply. The quote/image queue write ordering is unchanged (one line added to the success block). The `catch (CancellationException) { throw e }` guard, `RenderResult` handling, and the `renderedBitmap.recycle()` in `finally` are preserved.
>
> **Tests:** +10 plain-JVM tests, suite **70 (was 60), 0 failures**; `compileDebugKotlin`, `testDebugUnitTest`, `lint` green under JDK 21.
> - `ShuffleQueueCodecTest` (8): round-trip of comma-bearing ids, normal UUIDs, empty list, single element; legacy comma string and legacy single id read back; blank → empty; JSON-not-comma-join guard. Mutation-checked (reverting `encode` to `joinToString(",")` fails the comma tests).
> - `RotateWallpaperUseCaseTest` (2): font queue NOT persisted when `applyWallpaper` returns false, and NOT persisted when render yields no bitmap (also asserts quote/image queues stay empty). Mutation-checked (moving the font-queue write back into the selection block fails both).
>
> **Deferred (NOT done here):**
> - **Sub-point 2 (custom fonts ignored in shuffle):** ✅ done in Prompt 3 — see the top status note. (Sub-point 4's JSON queue serialization was the prerequisite that let `custom_<uuid>` ids persist safely in the font queue.)
> - **Sub-point 3 (non-atomic sequential `.first()` reads):** deferred as low-value/speculative. It would require adding an `observeRenderConfig()` snapshot API to `SettingsRepository`; the current per-field reads are not a known source of bugs, so changing it now is churn without demonstrated benefit (YAGNI).

**Files:**
- `domain/usecase/RotateWallpaperUseCase.kt` (lines 44–66, 119–120)
- `data/repository/DataStoreSettingsRepository.kt` (lines 289–296)

**Evidence:**
1. `settingsRepository.setFontShuffleQueue(updatedFontQueue)` is written at line 59 *before* image rendering or `applyWallpaper` succeeds (whereas quote and image queues are only persisted after `applied == true`).
2. Line 56 passes `QuoteFont.BUILTIN_FONTS` to `fontShuffleEngine.selectNext`, ignoring user-imported custom fonts in `filesDir/fonts/`.
3. Lines 44–53 make 9 separate sequential `.first()` reads against DataStore instead of reading one atomic `Preferences` snapshot.
4. `DataStoreSettingsRepository` serializes queues with `joinToString(",")` / `split(",")`, which breaks if any ID (such as a custom font path) ever contains a comma.

**Fix:**
Persist `updatedFontQueue` only after `applied == true`, include saved custom fonts in font shuffling, expose a single `observeRenderConfig()` flow from `SettingsRepository`, and serialize queues as JSON arrays.

---

### 80. `FontStorageManager` accepts unsupported `WOFF`/`WOFF2` fonts and loses custom font display names

> **Status:** ✅ Resolved — Both evidence sub-points fixed as part of the custom-font registry foundation (Prompt 1 of the font effort).
> - **Sub-point 1 (WOFF/WOFF2):** header validation moved to `FontStorageManager.isSupportedFontHeader(ByteArray)` and restricted to TrueType (`0x00010000`), OpenType (`OTTO`), and TTC (`ttcf`) only. The `wOFF` and `wOF2` cases were removed, so a WOFF/WOFF2 file is rejected and `saveCustomFont` returns null + deletes the temp file, instead of silently accepting a file that `Typeface.createFromFile` would render as default sans-serif.
> - **Sub-point 2 (display name):** import now captures the picked document's real name via `ContentResolver` + `OpenableColumns.DISPLAY_NAME` (falling back to the URI last path segment, then a generic label), strips the extension, and persists it as `displayName` in the new `custom_fonts` registry table. The hardcoded `"Custom Font"` no longer determines the stored name. (Note: `QuoteFont.findById`'s hardcoded `"Custom Font"` string is still present but is a *resolution-path* concern, not a *name-capture* one — it is scheduled to be replaced by registry-backed lookup in Prompt 2; the real name is already captured and persisted now.)
>
> **Supporting foundation added (Prompt 1, consumed by later prompts):** new `custom_fonts` Room table (`id` = `custom_<uuid>`, `displayName`, `filePath`, `dateAdded`) via `CustomFontEntity`/`CustomFontDao`; `MIGRATION_2_3` (DB `version = 2 → 3`, registered before `fallbackToDestructiveMigration()` so a v2 user keeps quotes/images); `FontRepository` extended with `saveCustomFont(): QuoteFont?`, `getCustomFonts()`, `observeCustomFonts()`, `deleteCustomFont(id)`, implemented by a new `RoomFontRepository` composing `FontStorageManager` (file I/O + validation + name, holds `Context`) with `CustomFontDao` (interface stays `Context`-free). The DAO→domain mapper populates `QuoteFont.customFilePath` from the row's `filePath` so a later prompt can do a missing-file check without a schema change. `deleteCustomFont` is row-only for now (font-file cleanup deferred to the #75 font half).
>
> **NOT done here (deferred by design, tracked elsewhere):** switching downstream id resolution from `custom_<path>` to the registry `custom_<uuid>` and `QuoteFont.findById` (Prompt 2); listing custom fonts in UI selectors (Prompt 2); including custom fonts in shuffle (#79 sub-point 2 / Prompt 3); font-file deletion (#75 font half / Prompt 3); ZIP backup of fonts. `DashboardViewModel.importCustomFont` intentionally still writes the legacy `custom_<absolutePath>` id so current rendering is unchanged.
>
> **Tests & verification gap:** +10 plain-JVM tests, suite **80 (was 70), 0 failures**; `compileDebugKotlin`, `testDebugUnitTest`, `lint` green under JDK 21. `FontStorageManagerTest` (6) proves TTF/OTF/TTC accepted and WOFF/WOFF2/garbage/short rejected (mutation-checked: re-adding WOFF fails `rejects_woff`). `RoomFontRepositoryTest` (4) proves registry insert/map/delete/observe with a fake DAO + mocked `FontStorageManager`. **Not plain-JVM-testable (per the #65/#93/#76/#75 precedent):** `Typeface.createFromFile`, the `ContentResolver`/`OpenableColumns.DISPLAY_NAME` query, and — highest-value gap — the actual `MIGRATION_2_3` execution. Because `exportSchema = false`, there is no generated schema to diff `MIGRATION_2_3`'s `CREATE TABLE` against, so a mismatch between the migration SQL and the `CustomFontEntity` columns would only surface at runtime on a real v2→v3 upgrade. The SQL here matches the entity (verified by reading), but this is exactly why the deferred instrumented `MigrationTestHelper` task should cover `MIGRATION_2_3` specifically.

**Files:**
- `data/local/FontStorageManager.kt` (`saveCustomFont`, `isValidFontHeader`, lines 13–69)
- `domain/model/QuoteFont.kt` (`findById`, lines 54–61)

**Evidence:**
1. `isValidFontHeader` (`lines 59-64`) explicitly permits `wOFF` and `wOF2` web font containers and saves them with a `.ttf` extension (`line 16`). Android's `Typeface.createFromFile(destFile)` (`line 27`) does not decode WOFF/WOFF2 and does not return `null` on unsupported formats — it silently returns `Typeface.DEFAULT`, causing `FontStorageManager` to accept unreadable fonts that silently render as system sans-serif.
2. `QuoteFont.findById` strips `custom_` and hardcodes `"Custom Font"` as the name instead of preserving the imported file's display name.

**Fix:**
Restrict `isValidFontHeader` to `TTF`/`OTF`/`TTC` formats (and preserve `.ttf`/`.otf` extensions), compare the loaded `Typeface` against `Typeface.DEFAULT` / `Typeface.SANS_SERIF` or parse the SFNT `name` table to verify valid decoding and extract the real font name.

---

### 86. `MainActivity` loses navigation state on configuration changes and grows an unbounded tab back stack

**File:** `MainActivity.kt` (`MainAppScreen`, lines 120–194)

**Evidence:**
1. `selectedScreenIndex`, `backStack`, `showSettingsScreen`, `showFontPreviewScreen`, and `showColorSchemePreviewScreen` (`lines 120-124`) use `remember` instead of `rememberSaveable`, resetting the user back to Dashboard on screen rotation or activity recreation.
2. Every tab click appends `index` to `backStack` (`lines 186-188`) without popping or deduplicating, so switching tabs repeatedly creates an arbitrarily deep back stack.
3. `val screens = listOf(...)` (`line 138`) is reallocated on every recomposition.

**Fix:**
Migrate to Jetpack Navigation Compose (`NavHost`) or persist screen route/stack with `rememberSaveable`, deduplicate tab history, and `remember` the `screens` list.

---

### 87. UI layout overflow in Zone Editor, hardcoded colors, and `DashboardViewModel` schedule state race

**Files:**
- `ui/zone/ZoneEditorScreen.kt` (lines 136–166, 185, 258–259)
- `ui/pools/PoolsScreen.kt` (lines 296, 634)
- `ui/color/ColorSchemePreviewScreen.kt` (line 244)
- `ui/font/FontPreviewScreen.kt` (line 233)
- `ui/dashboard/DashboardViewModel.kt` (lines 155–171)
- `ui/dashboard/DashboardScreen.kt` (lines 222–229, 460)

**Evidence:**
1. `ZoneEditorScreen.kt:136-166` places 4 `FilterChip`s (`"Horizontal"`, `"Vert Up"`, `"Vert Down"`, `"Long Text"`) in a non-scrollable `Row`, causing label wrapping/clipping on narrow screens.
2. `PoolsScreen.kt:296` (`Color(0xFFFF9800)`) and preview backgrounds/overlays use hardcoded hex colors instead of `MaterialTheme.colorScheme` tokens.
3. `DashboardViewModel.setScheduleEnabled` and `setScheduleInterval` read `scheduleState.value` (`SharingStarted.WhileSubscribed(5000)`), which can be stale if DataStore hasn't emitted yet or both are called rapidly.
4. `DashboardScreen.kt:460` tells the user *"Notification and storage permissions were denied"* even though only `POST_NOTIFICATIONS` was requested, and enables the schedule (`line 228`) regardless of permission denial.

**Fix:**
Add `horizontalScroll(rememberScrollState())` to `ZoneEditorScreen`'s top chip row, use `MaterialTheme.colorScheme` tokens, read latest `ScheduleConfig` atomically inside `settingsRepository` / `DataStore.edit` before scheduling, and align the permission dialog copy with the actual requested permission.

---

### 91. `AndroidManifest.xml` declares unnecessary `READ_MEDIA_IMAGES` and legacy icon/theme resources

**File:** `app/src/main/AndroidManifest.xml` (lines 5–6, 16, 19)

**Evidence:**
1. Lines 5–6 declare `READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`) and `READ_MEDIA_IMAGES`, even though the app exclusively uses Android Photo Picker (`ActivityResultContracts.PickVisualMedia`) and SAF (`OpenDocument`/`CreateDocument`) and never requests `READ_MEDIA_IMAGES` at runtime.
2. Line 16 uses `@android:drawable/ic_menu_gallery` instead of adaptive `mipmap/ic_launcher` icons, and line 19 uses legacy `@android:style/Theme.Material.NoActionBar`.

**Impact:**
Declaring `READ_MEDIA_IMAGES` without a core gallery-manager justification triggers Google Play Store Photo/Video Permissions policy rejections, and the stock menu icon looks broken on modern Android launchers.

**Fix:**
Remove `READ_MEDIA_IMAGES` and `READ_EXTERNAL_STORAGE` if Photo Picker + SAF cover all flows, add proper adaptive `ic_launcher` mipmaps, and switch to a Material 3 / DayNight NoActionBar theme.

---

### 92. Outdated dependencies, missing UI test/tooling setup, and legacy `kotlinOptions` DSL

**Files:**
- `gradle/libs.versions.toml` (lines 2–16)
- `app/build.gradle.kts` (lines 57–59, 68–91)

**Evidence:**
- `libs.versions.toml` still pins older releases (`kotlin = "2.0.21"`, `composeBom = "2024.11.00"`, `room = "2.6.1"`, `coil = "2.7.0"`).
- `app/build.gradle.kts` includes `androidx-compose-ui-tooling-preview` in `implementation` without `debugImplementation("androidx.compose.ui:ui-tooling")` or `ui-test-manifest`, and declares zero `androidTestImplementation` dependencies despite configuring `testInstrumentationRunner`.
- `kotlinOptions { jvmTarget = "17" }` uses the deprecated AGP DSL.

**Fix:**
Add `debugImplementation(ui-tooling)` + `androidTestImplementation` Compose UI test dependencies, upgrade `libs.versions.toml` dependencies consistently, and migrate `kotlinOptions` to `kotlin { compilerOptions { ... } }`.

---

### 93. Core-path catch blocks swallow coroutine `CancellationException` (worker / renderer / applier / preview loader)

> **Status:** ✅ Resolved — Added `catch (e: CancellationException) { throw e }` (importing `kotlinx.coroutines.CancellationException`) immediately before the existing general `catch` at four core-path sites: `WallpaperWorker.doWork()`, `CanvasWallpaperRenderer.renderWallpaper()`, `ContrastPreviewLoader.loadContrast()`, and `AndroidWallpaperApplier.applyWallpaper()`. This is the same bug class as #65, in the worker/render/apply path rather than the use case/backup repository.
>
> **What changed, per site:**
> - `worker/WallpaperWorker.kt` (`doWork`, try around `setForeground(getForegroundInfo())`): control flow confirmed to be "swallow and continue" — the catch only logs, and nothing after it depends on foreground promotion having succeeded (the worker null-checks the app, then runs `rotateWallpaperUseCase()` regardless). The new guard rethrows on cancellation so the scope cancels cleanly; a genuine OS foreground-rejection still falls through to the lenient log-and-continue path. No half-promoted state, because no later code assumes promotion.
> - `graphics/CanvasWallpaperRenderer.kt` (`renderWallpaper`, outer catch): guard added before `catch (e: Exception)`, after the typed `SecurityException`/`FileNotFoundException`/`OutOfMemoryError` catches (those are unchanged; `CancellationException` is a `RuntimeException`, so ordering it right before the general catch is correct).
> - `graphics/ContrastPreviewLoader.kt` (`loadContrast`): guard added before `catch (e: Exception)`; the existing `finally` that recycles the sampled bitmap is preserved and still runs on rethrow.
> - `graphics/AndroidWallpaperApplier.kt` (`applyWallpaper`, inside `withContext(Dispatchers.IO)`): guard added before `catch (e: Exception)` so cancellation propagates instead of being reported as `false` ("apply failed").
>
> **Two things were verified separately — do not read "untested" as "unsure if correct":**
>
> 1. **The guards are correct (verified by code review).** `CanvasWallpaperRenderer.renderWallpaper` and `ContrastPreviewLoader.loadContrast` both call `ContrastAnalyzer.analyzeContrast`, which is a genuine `suspend` function (`domain/engine/ContrastAnalyzer.kt`, `PaletteContrastAnalyzer`), so their try bodies contain a real cancellable suspension. `AndroidWallpaperApplier.applyWallpaper` wraps its body in `withContext(Dispatchers.IO)`, a genuine cancellable boundary. `WallpaperWorker.doWork` is a `CoroutineWorker` suspend body and `setForeground` is a suspend call. (`PaletteContrastAnalyzer.analyzeContrast` itself was left alone: it is `suspend` only to satisfy the interface and has no internal suspension point, so its synchronous catches are not this bug — see the excluded list in the audit.)
>
> 2. **The guards are not unit-testable in plain JVM (verified empirically, not assumed).** A throwaway probe test passed a mocked `Bitmap` to `renderWallpaper` and mocked `ContrastAnalyzer.analyzeContrast` to throw `CancellationException`; it printed `PROBE_RESULT=returned-normally`, proving execution never reached `analyzeContrast`. Root cause: `renderWallpaper` → `loadScaledBitmap` → `cropCenterFill` → `createBitmapSafely` → `Bitmap.createBitmap(...)`, which returns `null` under `testOptions.unitTests.isReturnDefaultValues`, so loading fails with `TransientError` and the method returns before the suspension point. By the same root cause the other three sites need real Android types: `AndroidWallpaperApplier` needs a real `WallpaperManager`, `ContrastPreviewLoader` needs real `BitmapFactory` decoding, and `WallpaperWorker` needs a real `CoroutineWorker` + Android `Context`/notification manager. None are reachable without Robolectric or an instrumented (`androidTest/`) suite, neither of which exists in this project. The probe test was removed after confirming this; no test ships for #93.
>
> Suite after the probe was removed: **51 tests, 0 failures** under JDK 21 (`JAVA_HOME=~/.jdks/ms-21.0.11 ./gradlew testDebugUnitTest`) — unchanged from before this fix, since the fix adds no runnable unit test.
>
> **Coverage-gap cross-reference:** this is the **second** finding (after #65's `ZipLibraryBackupRepository` methods) where a correct cancellation guard cannot be verified because the project has no `androidTest/` / Robolectric suite. The pattern is now visible across the worker, graphics render/apply/preview path, and the backup repository. This is the concrete argument for standing up an Android-framework test harness as its own task (see #92, which already flags the missing `androidTestImplementation` setup).

**Severity:** 🟠 High — two of the four sites are on the background-rotation critical path (`WallpaperWorker.doWork`, `CanvasWallpaperRenderer.renderWallpaper`).

**Files (originating pattern: #65):**
- `worker/WallpaperWorker.kt` (`doWork`, try around `setForeground(getForegroundInfo())`)
- `graphics/CanvasWallpaperRenderer.kt` (`renderWallpaper`, outer `catch (e: Exception)`)
- `graphics/ContrastPreviewLoader.kt` (`loadContrast`, `catch (e: Exception)` with bitmap-recycle `finally`)
- `graphics/AndroidWallpaperApplier.kt` (`applyWallpaper`, `catch (e: Exception)` inside `withContext(Dispatchers.IO)`)

**Evidence:**
Each site wrapped a cancellable suspend body in a general `catch` with no preceding `CancellationException` rethrow. In Kotlin coroutines `CancellationException` is an `Exception`, so structured-concurrency cancellation was suppressed: the worker swallowed cancellation and continued into rotation work; the renderer converted it to `RenderResult.TransientError` (which `RotateWallpaperUseCase` then treats as transient → `WallpaperWorker` schedules a spurious `Result.retry()`); the applier reported it as `false` ("apply failed"); the preview loader returned `DEFAULT_CONTRAST`.

**Impact:**
Spurious WorkManager retries of already-cancelled rotations, cancellation misreported as render/apply failure, and leaked work continuing after its scope was cancelled.

**Fix:**
Rethrow `CancellationException` before the general `catch` at all four sites (done). Longer term, add Robolectric/instrumented coverage so these guards and the #65 guards become verifiable.

---

### 94. ViewModel `viewModelScope.launch` catch blocks swallow coroutine `CancellationException`

> **Status:** ✅ Resolved — Added `catch (e: CancellationException) { throw e }` (importing `kotlinx.coroutines.CancellationException`) immediately before the existing general `catch` at every affected `viewModelScope.launch` block in the three ViewModels. Same bug class as #65/#93, in the UI layer. No test ships for this issue; the reason is explained below and is a different limitation than #65/#93.
>
> **Count correction:** the audit prose said "23 sites (14 + 6 + 3)", but its own `DashboardViewModel` line list had 13 entries, and the code has exactly **13** `DashboardViewModel` catch blocks with cancellable bodies (`rotateNow()` has no try/catch and was correctly excluded). Actual total fixed: **22** (13 + 6 + 3), not 23. The "14" was an off-by-one in the audit prose, not a missing site. No false positives: every one of the 22 wraps a real suspend call.
>
> **Sites fixed, per file:**
> - `ui/dashboard/DashboardViewModel.kt` — 13: `exportLibrary`, `importLibrary`, `setWallpaperTarget`, `setScheduleEnabled`, `setScheduleInterval`, `setAppThemeMode`, `setQuoteFontId`, `setIsBold`, `setIsItalic`, `setShuffleFonts`, `setTextColorScheme`, `setTextGlowEnabled`, `importCustomFont`. The `exportLibrary`/`importLibrary` `finally` blocks (which reset `_isBackupInProgress`) are preserved; a rethrow still runs `finally`.
> - `ui/pools/PoolsViewModel.kt` — 6: `setLandscapeHandlingMode`, `addQuote`, `updateQuote`, `deleteQuote`, `addImages`, `deleteImage`.
> - `ui/zone/ZoneEditorViewModel.kt` — 3: `updateRect`, `setTextOrientation`, `setQuoteFontId` (existing anonymous `catch (_: Exception) {}` left anonymous; added a named `catch (e: CancellationException) { throw e }` before each for consistency with #65/#93). No binding style or error-logging/`_message.emit` behavior in the `Exception` catches was changed; no signatures or launch-block structure changed; `rotateNow()` untouched.
>
> **Why no test ships (verified empirically, not assumed).** Unlike #93 (which needed the Android framework), these ViewModels are plain-JVM testable — but the guard here has no externally observable effect, for a structured-concurrency reason:
> 1. A `CancellationException` thrown inside a `viewModelScope.launch` body cancels **only that child job**. By coroutine design a child that cancels itself with `CancellationException` does not propagate to its parent, so `viewModelScope` stays active and a test observing the scope sees nothing.
> 2. The only side effect that differs between swallow and rethrow is the `catch` branch's `_message.emit(...)`. `_message` is a `MutableSharedFlow(replay = 0)` (rendezvous). A throwaway diagnostic collected `_message` while `exportLibrary` was driven with a repository that throws `CancellationException`, under `UnconfinedTestDispatcher`/`Dispatchers.setMain`: with the guard **present** AND **removed**, the collector saw `collected=[]` in both cases — the emit never reaches a collector in this harness, so "no message" is true either way. A first-draft assertion on message-absence therefore passed with the guard removed (vacuous); it was discarded rather than shipped (same discipline as #93).
> 3. `_isBackupInProgress` resets in `finally` on both paths, so it cannot distinguish either.
>
> Observing the launched child job's completion state (cancelled vs normal) would require exposing or injecting the `viewModelScope`/`Job`, i.e. a signature/structure change that was out of scope for this task. A Robolectric/instrumented harness would not help — this is coroutine semantics, not a framework stub. The guards are a correct, cheap defensive idiom; the limitation is about unit-observability, not correctness.
>
> **Coverage-gap cross-reference:** this is the **third** place (after #65's `ZipLibraryBackupRepository` methods and #93's worker/graphics sites) where a correct cancellation guard cannot be verified by the current test setup — but for a distinct reason: not "needs Android framework" (#93) and not "needs Android types in the body" (#65), rather "a self-thrown `CancellationException` in a fire-and-forget `viewModelScope.launch` has no externally observable effect without exposing the job". Worth recording alongside the #65/#93 note when deciding whether to stand up a richer test harness (see #92).
>
> Suite after this fix: **51 tests, 0 failures** under JDK 21 (`JAVA_HOME=~/.jdks/ms-21.0.11 ./gradlew testDebugUnitTest`) — unchanged, since this fix ships no runnable unit test.

**Severity:** 🟡 Medium — these run in `viewModelScope`, whose cancellation usually coincides with the ViewModel being cleared, so the practical blast radius is smaller than the #93 core-path sites; still an instance of the #65 pattern and worth sweeping.

**Files (originating pattern: #65; sibling of #93):**
- `ui/dashboard/DashboardViewModel.kt` (13 `viewModelScope.launch` blocks: `exportLibrary`, `importLibrary`, `setWallpaperTarget`, `setScheduleEnabled`, `setScheduleInterval`, `setAppThemeMode`, `setQuoteFontId`, `setIsBold`, `setIsItalic`, `setShuffleFonts`, `setTextColorScheme`, `setTextGlowEnabled`, `importCustomFont`)
- `ui/pools/PoolsViewModel.kt` (6 blocks: `setLandscapeHandlingMode`, `addQuote`, `updateQuote`, `deleteQuote`, `addImages`, `deleteImage`)
- `ui/zone/ZoneEditorViewModel.kt` (3 blocks: `updateRect`, `setTextOrientation`, `setQuoteFontId`)

**Evidence:**
Every listed block wraps a cancellable suspend call (`settingsRepository.set*`, `quoteRepository`/`imageRepository` mutations, `libraryBackupRepository.export/import`, `fontRepository.saveCustomFont`, or `_message.emit(...)`) in a `catch (e: Exception)` / `catch (_: Exception)` with no preceding `catch (e: CancellationException) { throw e }`. `DashboardViewModel.rotateNow()` is NOT affected (it has no try/catch).

**Impact:**
When a `viewModelScope` job is cancelled (ViewModel cleared, config change, or a superseding call), the `CancellationException` is caught and logged (or emitted to the snackbar as a bogus "Failed to…" message) instead of cancelling cleanly. Lower impact than #93 because the scope is usually ending anyway, but it still pollutes logs/snackbars and masks real cancellation.

**Fix:**
Add `catch (e: CancellationException) { throw e }` before each `catch (e: Exception)` / `catch (_: Exception)` in the listed blocks, importing `kotlinx.coroutines.CancellationException` (done).

---

## 🔵 Low

### 81. Backup XML rules only include `sharedpref`, ignoring Room, DataStore, and internal files

**Files:**
- `app/src/main/res/xml/backup_rules.xml` (lines 1–4)
- `app/src/main/res/xml/data_extraction_rules.xml` (lines 1–9)

**Evidence:**
Both XML files only contain `<include domain="sharedpref" path="." />`, while the app uses Room (`database`), DataStore (`file`), `imported_images/`, and `fonts/` — and does not use `SharedPreferences` at all.

**Fix:**
Explicitly include/exclude `database` (`wallpaper_db`), `file` (`datastore/wallpaper_settings.preferences_pb`, `imported_images/`, `fonts/`), or disable Android Auto Backup (`allowBackup="false"`) in favor of the built-in ZIP backup/restore if `content://` Photo Picker URIs cannot survive device transfer.

---

### 88. Dead code, typo extension, and unreset peek state on gesture cancellation

**Files:**
- `ui/zone/CropBoxGeometry.kt` (entire file, lines 1–88)
- `ui/zone/ZoneEditorViewModel.kt` (`importCustomFont`, lines 94–103)
- `ui/font/FontPreviewScreen.kt` (`isNullInEmpty`, line 285)
- `ui/components/CleanWallpaperPreviewScaffold.kt` (lines 68–81)

**Evidence:**
1. `CropBoxGeometry.kt` is unused in production (superseded by `CropBoxDragEngine.kt`) and only referenced by `CropBoxGeometryTest.kt`.
2. `ZoneEditorViewModel.importCustomFont` is never called anywhere.
3. `FontPreviewScreen.kt:285` defines `private fun String?.isNullInEmpty()` duplicating Kotlin stdlib `isNullOrEmpty()`.
4. `CleanWallpaperPreviewScaffold.kt:68-81` sets `internalIsCleanMode = true` during hold-to-peek without a `try { ... } finally { internalIsCleanMode = false; onCleanModeChange?.invoke(false) }`, leaving clean mode stuck if the pointer coroutine cancels mid-peek.

**Fix:**
Remove dead `CropBoxGeometry.kt` (and `CropBoxGeometryTest.kt`), remove unused `ZoneEditorViewModel.importCustomFont`, replace `isNullInEmpty()` with stdlib `isNullOrEmpty()`, and wrap the hold-to-peek loop in `try/finally`.
