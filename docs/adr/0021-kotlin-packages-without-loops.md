# 0021: The Kotlin packages of `shared/` depend on each other in one direction

- **Status:** Accepted
- **Date:** 2026-12-28
- **Feature:** [009-cleanup](../PRODUCT.md#009-cleanup), line 4
- **Design doc:** none, the user sees no change

## Summary for the Product Owner

Today the code of recording, importing, projects and tracks is tied in a knot: each part needs the others, so none can be tested or changed
alone. The main cause is one class, the one that records, which also creates and drives all the others. Three pull requests untie it:

1. **Shared words.** What a cut, a volume, a tempo or an autotune *is* moves to one place that every part can read. The project files then no longer
   need the tracks window. A small automatic check refuses any new knot from then on.
2. **Recording only records.** The class that records keeps only that. A new one, above all the others, creates them and connects them.
3. **Tests of the tracks window alone.** About 380 tests stop starting the recorder and the import. No app code changes.

I tried 1, 2 and the tracks window of 3 on a copy (not the import of 3): the PC tests that run here pass (1,474 before, and after 1 and 2; not the screen tests, which only CI runs). App code grows by about 80 lines in total, nearly all of them
`import` lines; nothing new is invented. **1 and 2 are worth doing, and 2 matters most. 3 is worth it because you asked for modules that can be tested alone, but
nothing breaks without it.** I advise against untying the screens now, and against cutting the big tracks class: more changes, no easier test.

## Context

Measured on `main` (5072724), by names used and not only by imports:

- Logic: `(root)`, `audio`, `edit`, `projects`, `record` and `tracks` are one loop. Its causes are few:
  - `RecordController` creates the tracks, import and projects controllers, and calls them. No other file of `record` uses `edit`, `projects` or `tracks`.
  - `projects` reads and writes plain data that is declared in `tracks` (`Edit`, `Gain`, `Autotune`, the limits, `TimeLine`).
  - `NativeTunerEngine` (`audio`) implements `RecorderEngine`, declared in `record`.
  - `RecordWiring.kt` is in the root package, which `audio`, `edit` and `tracks` use for `loadNativeLibrary`, `AudioEngine` and `Note`.
- Screens: `ui` and its 7 sub-packages are a second loop. No logic uses `ui`.

## Options

| Option | For | Against |
|---|---|---|
| **Packages, and one test that holds the list of allowed dependencies** | Moves only. The test takes 0.1 s in an existing job | The compiler does not refuse a loop, the test does |
| Gradle modules | The compiler refuses a loop | Two builds compile `shared/` (ADR 0006), so every module exists twice; `internal`, used across packages, would have to become public; more to configure in a CI that already takes 5 min |
| Interfaces between the features, an event bus, a dependency injection library | | New code for what a few function parameters do, as `TracksController` and `ImportController` already have |
| Move `RecordController` whole to the top package | One file moved, no loop left | Recording still cannot be tested without all the others |
| `projects` on top of `tracks` | | `ProjectSession`, `ProjectFiles` and `ProjectWork` need both; the files would depend on the window |

## Decision

### Allowed dependencies

A package uses only those on its line. Nothing uses `wiring` but `ui` and the two apps, and nothing but the apps uses `ui`.

| Package | What it is | May use |
|---|---|---|
| `(root)` | Native library, sound of the Piano | nothing |
| `model` | Plain data and pure rules, shared | nothing |
| `settings` | Settings | `model` |
| `audio` | Microphone, tuner | `(root)`, `model`, `settings` |
| `record` | The take, playback, the recordings folder | `audio` |
| `edit` | The import (the name stays, for JNI) | `(root)`, `record` |
| `projects` | The files of the projects | `model`, `record`, `settings` |
| `tracks` | The tracks window | `(root)`, `model`, `projects`, `record` |
| `wiring` (new) | Creates and connects the controllers | `audio`, `edit`, `projects`, `record`, `tracks` |

**`tracks` uses `projects`, never the reverse**: a project file is plain data that can be read, written and tested without a window.

### What moves

| What | From | To | PR |
|---|---|---|---|
| `RecorderEngine.kt` (with `TakeResult`) | `record` | `audio` | 1 |
| `FrameRange.kt` (with `EditKind`) | `edit` | `model` | 1 |
| `TimeLine.kt` | `tracks` | `model` | 1 |
| `Edit`, `Gain`, `MAX_EDITS`, `MAX_GAINS`, `MAX_COPIES`, `SAME_TEMPO`, `SLOWEST_TEMPO`, `FASTEST_TEMPO` | `tracks/Track.kt` | `model/Edit.kt` | 1 |
| `Autotune`, `MusicalKey`, `NoteFix`, `MAX_FIXES` | `tracks/Autotune.kt`; the rest is renamed `tracks/PitchMap.kt` | `model/Autotune.kt` | 1 |
| `Selections.kt`, `Viewport.kt`, `WaveformGeometry.kt` (only the window uses them) | `edit` | `tracks` | 1 |
| `NoTrackEngine` | `RecordController.kt` | `tracks/TrackEngine.kt` | 2 |
| `RecordWiring.kt`, and from `RecordController`: the three other controllers, `canEdit`, `edit`, `awaitSafetyCopy`, the rest of `start` and `setForeground` | root, `record` | `wiring/AppControllers.kt` | 2 |

`Recording`, `RecordingNames` and `RecordingStore` stay in `record`: once it uses only `audio`, no loop goes through them.

**Left as they are:**

- **`TracksController`** (1,621 lines). Its tools, searches, player and project part are classes already, and PR 3 shows that the window can be tested alone. A split
  would add calls between the pieces and no easier test.
- **The screens loop.** Estimate, not tried: 4 files and about 8 functions to move, and the imports of about 20 files. The screen tests start the whole app on purpose, so none
  would become simpler. If you want it later, the order is `ui.edit` → `ui.tracks` → `ui.record` → `ui`, with `AppShell` and `ToolRegistry` in `ui.shell`.

### What must not change

- **JNI.** `NativeAudioEngine` (root), `NativeTunerEngine` (`audio`), `NativeImportEngine` (`edit`), and `NativeTrackEngine`, `NativePitchEngine`, `NativeBeatEngine` (`tracks`) do not
  move: 63 native functions carry their names. Nothing else is named in C++, which looks up no class, method or field. The release build does not shrink or rename (`isMinifyEnabled = false`).
- **Saved files.** No class or package name is written: `ProjectText` has its own words (`"fadein"`), the settings use keys and the names of enum values, which stay.
- **Threads and order.** The start, the leaving of the app and the end of a take do the same things, on the same threads, in the same order.

## API

All in `shared/`, called on the main thread unless noted.

```kotlin
package com.muffledduck.app.record

class RecordController(
    engine, store, calls, audio, scope, engineDispatcher, postToMain, clock, maxSeconds, playbackTailMs, log, playback, sharer, // as today
    /** Before a take gets the microphone. */
    private val onTakeStarts: () -> Unit = {},
    /** Once a take is saved or given up. */
    private val onTakeEnds: () -> Unit = {},
    /** A file that is not renamed or deleted. */
    private val inUse: (File) -> Boolean = { false },
) {
    /** The recordings folder was read again. */
    internal fun show(list: List<Recording>)

    /** [first], the recovery, [then] and the list, on the engine thread; what [then] gives is done with the list, on the main thread. */
    fun start(first: () -> Unit = {}, then: () -> (() -> Unit) = { {} })
}
```

```kotlin
package com.muffledduck.app.wiring

/** Replaces createRecordController, with the same parameters. Created once, by each app. */
class AppControllers internal constructor(/* those of createRecordController */) {
    val record: RecordController
    val tracks: TracksController
    val importer: ImportController
    val projects: ProjectsController
    fun start()
    fun canEdit(): Boolean
    fun edit(recording: Recording)
    fun setForeground(value: Boolean)
    /** Not on the main thread. */
    fun awaitSafetyCopy(limitMs: Long): Boolean
}
```

- `onTakeStarts` stops the import, then blocks the window, at the exact place of today's two calls: after the check that the phase is `Idle`, before the phase changes. `onTakeEnds` is
  called between the change of the state and `setInputHold(None)`.
- `AppControllers.setForeground(false)`: `tracks.pause()`, `record.setForeground(false)`, then the flush of the safety copy. During a take the window is already paused, so this is today's order.
- The two passes of `start` keep **one** post to the main thread, so that both lists still appear together.
- `ToolContext` takes `controllers` in place of `record`, and has `record`, `tracks`, `importer` and `projects` as getters. `context.record.tracks` becomes `context.tracks`.
- `PcLoop`, `Closing` and `AppForeground` take an `AppControllers`.

## Tests

| Package | What its tests need today | After |
|---|---|---|
| `model`, `settings` | nothing | the same, and `TimeLineTest` |
| `record` | constructing `RecordController` creates tracks, import and projects | fakes of `audio` and of the recorder only (PR 2) |
| `projects` | `ProjectTextTest` and `ProjectStoreTest` need types of `tracks` and `edit` | `model`, `record`, `FakeDisk` (PR 1) |
| `tracks`, the window | the whole app | `TracksController` with its files and the player (PR 3) |
| `edit`, the import | the whole app | `ImportController`, a `RecordingStore` and a `blocked` flag (PR 3) |
| `wiring` | does not exist | the whole app: what one controller does to another |

- **`PackagesTest`** (`apps/pc/src/test/.../app/`, about 40 lines, no change of the CI): holds the table above, reads every `com.muffledduck.app.…` name in `shared/src/main`, and fails with the file and the name. An
  unknown package fails too. `ui` is not in it. Tried: 0.08 s, and it refuses an import of `tracks` added to `projects`. PR 1 adds it with the extra dependencies that are left; PR 2 removes them.
- **Fixtures.** PR 2: `TestRig.create` returns `AppControllers`; `TestApp` and `TestWindow` get `controllers`. PR 3: `TestWindow` creates only the window, and `TestAppWindow`, which extends it, the whole app.
- Tests move with what they test. None is removed or weakened: the number of tests before and after is in each pull request.

## Parts and tasks

Each pull request is released alone and leaves the app working. Sizes measured on the copy, with `git diff --numstat -M`.

| PR | App code: lines moved | App code: added / removed (net) | Tests: added / removed (net) | Risk |
|---|---|---|---|---|
| 1. Shared words | about 310 | 204 / 142 (**+62**) | 234 / 150 (+84), and `PackagesTest` | Very low: the compiler finds every mistake |
| 2. Recording only records | about 160 | 331 / 311 (**+20**) | 507 / 482 (+25) | Medium: start, leaving and closing of the app |
| 3. The window alone | 0 | 0 | fixture +68; about 24 tests move | None for the app |

The net lines of PR 1 are imports: files that shared a package now name what they use. Safest first; 1 also makes 2 smaller. Each is one task for one developer, except PR 3: the window and
the import are two tasks that can run in parallel.

**PR 1. Shared words.** For the PO to try: open a project saved before the update, with a cut, an autotune and a tempo; change something, save, open it again.

- `PackagesTest` passes: `projects` uses neither `tracks` nor `edit`, `tracks` does not use `edit`, `audio` does not use `record`. Still allowed until PR 2: `record` → `edit`, `model`, `projects`, `tracks`, and root →
  `audio`, `edit`, `projects`, `record`, `tracks`.
- `ProjectTextTest`, `ProjectStoreTest` and `SafetyCopyTest` change only in their imports.

**PR 2. Recording only records.** For the PO to try: record and stop; press **Record** during an import, and with tracks playing; leave the app during a take, come back; close the app with unsaved tracks, open it, **Continue**.

- `PackagesTest` passes with exactly the table above.
- `grep -rE "app\.(edit|projects|tracks|wiring)\." shared/src/main/kotlin/com/muffledduck/app/record` finds nothing.
- `RecordControllerTest` creates its controller without a fake of the import, the tracks or the projects. Its 3 tests of the whole app move to `wiring/AppControllersTest`, beside it in `android/app/src/test`.
- The comments "Created by RecordController" and "Set by RecordController" are corrected, and the class trees of `docs/ARCHITECTURE.md`.

**PR 3. The window alone.** Nothing to try on the phone.

- `AutotuneControllerTest`, `RepeatToolTest`, `TempoToolTest`, `VolumeToolTest`, `TracksControllerTest` and the first class of `MatchToolTest` use `TestWindow`. Their tests of a take, an import or the list move to
  `TracksAndTakesTest`, which uses `TestAppWindow`, as `ProjectWindowTest` does.
- `ImportControllerTest` creates an `ImportController`; its tests that need a take or the window (about 14 of 30) move to `wiring/ImportAndTakesTest`. This part was not tried: if it needs more than 40 new lines, leave it.
- `git diff --name-only origin/main...HEAD -- '*/src/main/*'` is empty.

**For PR 1 and PR 2:**

- `gh workflow run ci.yml --ref <branch>` passes before the merge. For 1, because the pull request does not compile `androidTest/`, whose imports change; for 2, because it touches the app lifecycle and the closing on Windows.
- `git diff --stat origin/main...HEAD -- bridge android/app/src/main/cpp apps/pc/native android/app/src/test/screenshots.sha256` is empty.
- **History:** a first commit only moves whole files (`git mv`) and corrects package and import lines; the next ones cut and change. So `git log --follow` works and the review reads the small commits. Merge
  with a merge commit, as today, not a squash. `RecordWiring.kt` becomes `wiring/AppControllers.kt` this way.

## Consequences

- A change of the import, the projects or the window no longer touches the class that records. A new feature is connected in `AppControllers`.
- The list of dependencies is code: to allow a new one, someone edits `PackagesTest`, and the review sees it.
- `AppControllers` knows everything, by design. It must hold connections only; a rule found there belongs to a feature.
- Branches open during PR 1 or 2 will conflict on imports: do them with no other feature in progress.
- The limit of 5 minutes has no margin (4 min 51 s and 5 min 7 s on the last two code pull requests). This work adds 0.1 s.
- **Not checked:** the screen tests and the Android build do not run in the container. On the copy, the PC screens and their tests compile, and 66 of the 69 tests of `RecordController` pass on the PC (the other 3 are those that move); CI must prove the rest.
