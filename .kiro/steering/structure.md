# Structure & Conventions

## Engineering principles

- Follow SOLID so the code stays open to change: depend on the `domain`
  interfaces, not concrete `data`/`graphics` classes; keep each class single-purpose;
  prefer extending behavior over editing stable code. The `ui → domain ← data`
  direction below is the concrete expression of this — don't break it.
- Keep it simple. Don't overcomplicate. Apply YAGNI: build what the current task
  needs, no speculative abstraction, no unrequested features or refactors. The
  simplest design that respects SOLID wins.
- Stop and ask when anything is unclear — ambiguous requirements, a consequential
  or hard-to-reverse decision, or a change that would cross these boundaries.
  Don't guess and don't silently expand scope.
- This is open-source software judged on quality, privacy, and reliability (see
  product.md). Prefer correct and clear over clever.

## Architecture

Clean Architecture with a strict dependency direction: `ui` → `domain` ← `data`.
The `domain` layer must not import `data` or Android framework types (with one
documented pragmatic exception: `Bitmap` is used as a generic type argument in the
rendering interfaces). Enforce dependency inversion; regressions here recur.

Package root: `com.example.wallpaperapp` (source package and `namespace`).
`applicationId` differs (`com.wallpaperapp.app`) — this mismatch is intentional-ish
and tracked; don't "fix" it unprompted.

## Layout (`app/src/main/java/com/example/wallpaperapp/`)

- `domain/` — pure Kotlin. `model/`, `repository/` interfaces, `engine/`
  (`ShuffleEngine`, `ContrastAnalyzer`, `WallpaperRenderer`, `RenderResult`),
  `applier/`, `scheduler/`, `usecase/` (`RotateWallpaperUseCase` is the core
  orchestrator).
- `data/` — `local/db/` (Room entities, DAOs, `WallpaperDatabase`),
  `local/FontStorageManager`, `repository/` (Room + DataStore + ZIP backup impls),
  `engine/ShuffleBagEngine`.
- `graphics/` — Android rendering: `CanvasWallpaperRenderer`, `PaletteContrastAnalyzer`,
  `QuoteTextCanvasDrawer`, `AndroidWallpaperApplier`, `ContrastPreviewLoader`,
  `LandscapeOrientationTransformation`.
- `ui/` — Compose screens by feature: `dashboard/`, `pools/`, `zone/`, `color/`,
  `font/`, `settings/`, plus `components/`. Each screen has a `*Screen` composable
  and a `*ViewModel`.
- `worker/` — `WallpaperWorker` (CoroutineWorker) and `WorkManagerScheduler`.
- `di/AppContainer.kt` — manual DI; `MainActivity` and `WallpaperApplication` wire it.

## Conventions

- ViewModels expose state as `StateFlow` and transient events via `SharedFlow`
  (e.g. `message`). A screen MUST collect its ViewModel's message/event flow and
  host a `SnackbarHost`, or user-facing feedback is silently lost — this has
  regressed repeatedly.
- Prefer `collectAsStateWithLifecycle()` over `collectAsState()` in composables.
- Wrap every mutating `viewModelScope.launch` in try/catch; re-throw
  `CancellationException` before catching `Exception` in suspend functions that use
  `try/catch(Exception)` (otherwise structured-concurrency cancellation is swallowed
  and WorkManager retries spuriously).
- Bitmaps: decode downsampled, catch `OutOfMemoryError`, recycle intermediates in
  `finally`. Distinguish permanent vs. transient render failures via `RenderResult`;
  only delete a user's image on a permanent URI error, never on OOM/transient I/O.
- Keep preview and `CanvasWallpaperRenderer` paths in parity (see product.md).
- UI strings: `strings.xml` exists but is largely unwired; new user-facing text
  should go through `stringResource(R.string.*)`.

## Version control

We follow GitHub Flow: `main` is the only long-lived branch; all work happens on
short-lived `feature/*` branches merged back into `main` via pull request.

- Never commit directly to `main`, and never push to `main`. Create a
  `feature/<short-topic>` branch off the latest `main` before starting work, and
  do all commits there.
- Commit changes once a unit of work is complete and it makes sense to commit —
  typically when a fix/feature compiles, its tests pass, and it stands on its own.
  Don't leave finished work piling up uncommitted across tasks.
- One logical change per commit. Keep unrelated work in separate commits (e.g. a
  bug fix, a steering/docs edit, and a dependency bump are three commits, not one).
  Keep an ISSUES.md status update in the same commit as the fix it describes.
- Write clear messages: a concise subject line stating what changed and why;
  reference the ISSUES.md number when the commit resolves or advances one
  (e.g. `fix(issue-93): rethrow CancellationException in core-path catch blocks`),
  matching the existing `git log` convention.
- Push the `feature/*` branch and open (or update) a PR into `main` to deliver the
  work. The agent MAY push feature branches and open PRs, but MUST NOT push to
  `main`, merge its own PR, or force-push anything. Merging is the user's decision
  and `main` is branch-protected.
- CI (`ci.yml`), CodeQL, and Dependency Review run on the PR. A PR should be green
  on all checks before it's considered ready to merge.
- Stage deliberately. Don't `git add -A` blindly; review `git status` and stage
  only the files belonging to the commit you're making. Don't commit secrets,
  local build output, or the gitignored `.kiro/` steering and the `*.md` logs.

## Testing

- JVM unit tests live in `app/src/test/`. No instrumented/Compose tests exist.
- `Bitmap`/`Canvas`/`Typeface` code can't be exercised in plain JVM tests; don't
  claim such paths are "tested" without Robolectric or instrumented coverage.

## Project docs vs. reality

- `PROGRESS.md`, `ISSUES.md`, and `AGENT_CONVERSATION.md` are a running log from
  prior agent sessions. Many items are marked "✅ Resolved" and several later
  "🔄 Recurring (Regression)". Treat these as leads, not ground truth — verify
  against the actual code before acting. `ISSUES.md` #75–#92 (minus a few) are the
  currently open findings.
- These three `.md` logs are large and change often; they are ignored by Git.
