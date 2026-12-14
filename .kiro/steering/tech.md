# Tech & Build

## Stack

- Language: Kotlin `2.0.21`, Java/JVM target 17.
- UI: Jetpack Compose (BOM `2024.11.00`), Material 3, single-Activity.
- Build: Android Gradle Plugin `8.13.2`, Gradle wrapper `8.13`, KSP, version catalog
  in `gradle/libs.versions.toml`.
- Persistence: Room `2.6.1` (quotes, images), DataStore Preferences `1.1.1`
  (settings, shuffle queues, theme).
- Background: WorkManager `2.10.0` (`WallpaperWorker`, `WorkManagerScheduler`).
- Images: Coil `2.7.0`, AndroidX Palette `1.0.0`, ExifInterface `1.3.7`.
- DI: manual, via `di/AppContainer.kt` (no Hilt/Dagger).
- Tests: JUnit4, `kotlinx-coroutines-test`, Mockito + mockito-kotlin, `org.json`.
  JVM unit tests only; no `androidTest/` (instrumented) suite exists yet.

## Build environment — READ THIS FIRST

The build works, but NOT with the system-default JDK. You must pick the right JDK.

- Verified building clean: `JAVA_HOME=~/.jdks/ms-21.0.11 ./gradlew clean compileDebugKotlin`
  → BUILD SUCCESSFUL (one deprecation warning, no errors).
- The system default JDK is OpenJDK **27** (`/usr/lib/jvm/java-27-openjdk`). Gradle
  `8.13` only supports Java up to ~23/24, so running the wrapper under the default
  JDK fails immediately with a bare `27.0.1.1` error. This is an environment/JDK
  mismatch, NOT a project defect.
- Android Studio builds this project fine because it uses a JDK 21 from `~/.jdks/`.
  Compatible JDKs present on this machine (installed by Studio): `~/.jdks/ms-21.0.11`
  (JDK 21 LTS) and `~/.jdks/corretto-23.0.2` (JDK 23). Either works.
- `app/build.gradle.kts` defines no `jvmToolchain(17)` and `settings.gradle.kts` has
  no Foojay resolver, so Gradle will not auto-provision a JDK; you must point it at
  one of the above.

For any Gradle command from the shell, prefix it with a compatible JDK:

```bash
export JAVA_HOME=~/.jdks/ms-21.0.11   # or ~/.jdks/corretto-23.0.2
```

## Dependency versions are a moving target — CHECK gradle/libs.versions.toml

Android Studio's upgrade assistant may rewrite build config on disk while open
(observed in a prior session: Gradle 8.13→9.6.0, AGP 8.13.2→9.5.3, Kotlin
2.0.21→2.2.10, KSP →2.3.6, plus a new `gradle/gradle-daemon-jvm.properties`).

- The committed, known-good set is Gradle `8.13` + AGP `8.13.2` + Kotlin `2.0.21`
  + KSP `2.0.21-1.0.28`. This set builds under JDK 21.
- The AGP-9 upgrade set did NOT build here: AGP 8.x fails against Gradle 9.6.0
  ("Gradle internal API removed"), and KSP 2.3.6 crashed Room processing with
  `IllegalStateException: unexpected jvm signature V`. A half-applied mix of old and
  new versions fails in confusing ways.
- Before building or diagnosing a build failure, run `git status gradle/` and
  `git diff gradle/libs.versions.toml gradle/wrapper/gradle-wrapper.properties`. If
  the working tree diverges from HEAD, restore the committed versions first, then
  build. Treat the AGP-9 migration as a deliberate, all-at-once task, not something
  to leave half-applied.

Always run the build and confirm; don't trust a "BUILD SUCCESS" claim in
`PROGRESS.md` / `AGENT_CONVERSATION.md` without reproducing it.

## Common commands

```bash
export JAVA_HOME=~/.jdks/ms-21.0.11
./gradlew compileDebugKotlin        # compile only
./gradlew testDebugUnitTest         # JVM unit tests
./gradlew assembleDebug             # debug APK -> app/build/outputs/apk/debug/
./gradlew assembleRelease           # release build (see signing note below)
```

## Release config caveats

- `signingConfigs.release` silently falls back to the debug keystore when
  `KEYSTORE_FILE` is unset. Treat any release artifact built without explicit
  release credentials as debug-signed; do not publish it.
- `applicationId` is `com.wallpaperapp.app` but the `namespace` and all source
  packages are still `com.example.wallpaperapp`. Leave the namespace/package alone
  unless explicitly asked; renaming touches every file and the R class.
- Release build has `isMinifyEnabled`/`isShrinkResources` on; keep `proguard-rules.pro`
  in sync when adding reflection-based or Room/WorkManager-touching code.

## Verification expectations

- After any code change, compile and run `testDebugUnitTest` with
  `JAVA_HOME=~/.jdks/ms-21.0.11` (or the corretto-23 JDK).
- When touching the render/preview pipeline, remember unit tests cannot cover
  `Bitmap`/`Canvas` behavior (no Robolectric/instrumented tests yet); reason
  carefully and state what you could not verify.
