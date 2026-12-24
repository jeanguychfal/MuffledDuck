# 0009: The app owns the editor; it plays a temporary file through the existing player

- **Status:** Accepted by the PM, PO review at delivery
- **Date:** 2026-12-23
- **Feature:** 003-waveform-editing
- **Design doc:** [003-waveform-editing](../design/003-waveform-editing.md)
- **Partly replaced by [0010](0010-edit-tab-import.md#what-changes-in-adr-0009):** the editor has its own tab, and a take can run while it is open. Lines marked *(0010)* are no longer right
- **Partly replaced by [0012](0012-tracks-as-data.md#what-changes-in-earlier-adrs):** one controller and one window for the edits and the mix; saving becomes Export. The preview through the existing player, the drawing and the [screenshot hashes](#screenshot-hashes) are still right

Playback, saving, state and screens, for the phone and the PC. [ADR 0008](0008-edit-library.md) covers the edits themselves.
The [task list](#tasks) at the end is for both.

## Context

- The two players differ. `AndroidFilePlayer` is `MediaPlayer` on a file, with audio focus and headphones. `PcFilePlayer` loads the file into a C++
  `ClipRenderer`. Both play a file from a position to its end, and go back to 0 there.
- `PlaybackController` already closes the microphone, pauses for a call, a tab change or the background, and reports a refusal.
- `AppShell` opens the microphone from what the visible tool needs. The banner shows only if a tool needs the microphone.
- `RecordingStore.recover()` turns every `.wav.part` into a recording, with a notice.
- The PC ends 4.5 s after the window is closed, once the tasks queued on `audio-control` are done, 5 s at the latest.

## Options

| Question | Chosen | Rejected |
|---|---|---|
| Playing edits that are not saved | **Write exactly what must be heard to a temporary WAV, and give it to the existing `FilePlayer`.** Same code as *Save*. Focus, calls, headphones and lost speakers work as today | A C++ player that renders while playing: a thread and a ring buffer, a new Oboe output, and audio focus done again. About two more tasks, to save under 1 s of waiting |
| Stopping at the selection's end | **The temporary file holds only the selection**, so it ends by itself, to the sample | Whole file and a timer that pauses: late by a timer and the player's latency, and different on each platform |
| Where the editor's state lives | **`EditController`, created once for the app**, like the take | `rememberSaveable`: loses the undo steps on a tab change, and peaks are too large for Android's saved state |
| Name of an unfinished save | **`<name>.wav.saving`, same folder**: `recover()` deletes it without a notice; the last step is a rename | `.wav.part`: recovered with a notice. The cache folder: a rename between two disks can fail |
| The phone's back button | **One function per platform, `SystemBack`**, as `PianoKeyboardView` (ADR 0006) | A parameter through `AppShell` and `MuffledDuckApp`: the shell would have to know about the editor |
| Thread of the work | **`audio-control`**, whose order replaces locks: a save is finished before the PC closes | A thread of its own: `Closing` would have to wait for two |

## Decision

```
RecordController ── editor: EditController ── EditEngine / EditSession (NativeEditEngine: JNI, EditHost)
        │                    ├── RecordingStore      name, partial file, rename, delete
        │                    └── PlaybackController  the same one as the list's
RecordTool (0010: EditTool): the editor if one is open, else the list      ui/edit/: EditorScreen, Waveform, Overview
```

### Playback

| Asked | File played | Position 0 of the file |
|---|---|---|
| No selection, no edit | The original | Start of the recording |
| No selection, edits | `preview.wav`: the whole edited sound | Start of the recording |
| Selection | `preview.wav`: the selection only | Start of the selection |

- **▶**: `playback.close()`, `write` on `audio-control` (not synced), then on the main thread `playback.play(Recording(name, preview, size, ms))` and
  `seekTo`. If the same part of the same version is still open in the player, only `seekTo` and `play`.
- The button shows **❚❚** from the tap. A pause, a tab change, the background, an edit or a selection during the writing cancels the wish to play.
- The cursor is always the file's start in the recording plus the player's position. At the end both players report 0, so the cursor goes where the design wants it.
- A tap inside the part that plays is a `seekTo`. A tap outside the selection writes the whole sound, then goes on: a short silence.
- `preview.wav` is in `cacheDir` on the phone and in the data folder on the PC. It is deleted when the editor closes and when the app starts.
- A preview that cannot be written (disk full) gives "Cannot be played now." and a log line.
- No change in either player. The unedited file starts at once.

### Microphone, banner and screen

*(0010: the Edit tool has no needs; none of this special case is left.)* `AppShell` gives `setNeeds(emptySet())` while the Record tab shows an open editor, and the tool's needs otherwise. The microphone closes, and the banner
goes with it, since nothing needs a permission. No other change in `AudioController`. `KeepScreenOn` already follows the playback. The **Edit** click empties them too, before
`open`: otherwise closing a playback of the list would start the microphone during the load (found by the review of task 6).

### Saving

1. Main thread: `playback.close()`, state *Saving*.
2. `audio-control`: `store.newEdit(name)`, `write(whole, durable = true)`, `store.commit()` (rename), `store.list()`.
3. Main thread: the new list, and the editor closes. If a step failed: the partial file is deleted, the edits stay, the message shows.

- **PC closing:** nothing changes in `Closing`. The save is queued before its last task, so it ends first: 48 ms measured for 2 minutes. If the 5 s run out, a `.saving`
  file is left and deleted at the next start.
- **Phone in the background:** the process goes on after `ON_STOP`, and 2 minutes need under a second (assumption of ADR 0008). A save of 30 minutes may be stopped by
  Android; that is the "killed" case of the design.

### State, tab change, rotation

Everything is in `EditState`, the open question and the visible part included, so a new screen or layout only reads it. The visible part is kept in
frames: its start and its length do not depend on the width. Fingers in progress are not kept.

While an edit, an undo or a save is worked out (`busy`), the buttons are disabled and touches on the waveform do nothing, as its length is about to change.

### Drawing

`EditState.peaks` holds one value for 64 samples. Each column takes the largest of those it covers, in Kotlin while drawing: 0.12 ms for 2 minutes,
3.7 ms for 30 (C++ measurement). At the closest zoom, 1 s, that is 750 values across the screen. The columns are computed again only when the peaks, the
view or the size change (`drawWithCache`), and the cursor is drawn apart.

## API

Package `com.muffledduck.app.edit`, in `shared/`. Main thread, unless said otherwise.

```kotlin
data class FrameRange(val first: Long, val end: Long)          // without end
enum class EditKind { Trim, Cut, FadeIn, FadeOut }             // same order as edit::EditKind

/** NativeEditEngine, through JNI. audio-control thread. Null: cannot be edited; the reason is logged. */
fun interface EditEngine { fun open(file: File): EditSession? }
/** audio-control thread only. Null or false: it failed, and nothing has changed. */
interface EditSession {
    val sampleRate: Int
    val minFrames: Long
    val numFrames: Long                                        // of the edited sound
    fun peaks(): FloatArray?
    fun apply(kind: EditKind, range: FrameRange): FloatArray?  // the new peaks
    fun undo(): FloatArray?
    fun write(range: FrameRange, file: File, durable: Boolean): Boolean
    fun close()
}

enum class EditPhase { Opening, Unavailable, Ready, Saving }
enum class EditProblem { CannotPlay, NotSaved }
class EditState(                                               // a data class
    val name: String, val phase: EditPhase = EditPhase.Opening,
    val sampleRate: Int, val numFrames: Long, val minFrames: Long,
    val peaks: FloatArray, val scale: Float,                   // min(20, 1 / loudest), set on opening
    val cursor: Long, val selection: FrameRange?, val view: FrameRange,
    val edits: Int, val busy: Boolean, val playing: Boolean,
    val problem: EditProblem?, val askingToDiscard: Boolean,
) { val canTrim: Boolean; val canCut: Boolean; val canFade: Boolean; val canUndo: Boolean; val canSave: Boolean }

/** Created by RecordController, once for the app. Outcomes of an editor closed meanwhile are recognized by a number and ignored. */
class EditController(engine: EditEngine, store: RecordingStore, previewFile: File?, playback: PlaybackController, scope: CoroutineScope,
                     engineDispatcher: CoroutineDispatcher, postToMain: (() -> Unit) -> Unit, log: (String) -> Unit,
                     onSaved: (List<Recording>) -> Unit) {
    val state: StateFlow<EditState?>                           // null: the list is shown
    val isOpen: StateFlow<Boolean>                             // (0010: `recording`) apart, so that the shell is not redrawn with the cursor
    fun open(recording: Recording)                             // closes the playback of the list first (0010: no longer; may ask to replace the open one)
    fun leave(); fun cancelLeaving(); fun discard()            // leave() asks if there are edits, and does nothing while saving
    fun tap(frame: Long)
    fun select(range: FrameRange)                              // already within the rules of Selections
    fun removeSelection()
    fun show(view: FrameRange)
    fun play(); fun pause()                                    // pause() also cancels a playback being prepared
    fun apply(kind: EditKind); fun undo(); fun save()
}

/** Pure functions, in frames. */
internal object Viewport {                                     // never shorter than 1 s, nor longer than the recording
    fun zoom(view: FrameRange, factor: Double, anchor: Long, numFrames: Long, sampleRate: Int): FrameRange   // the anchor stays in place
    fun moveTo(view: FrameRange, first: Long, numFrames: Long): FrameRange
    fun showing(view: FrameRange, frame: Long, numFrames: Long): FrameRange                                  // centered on it if it is outside
    fun following(view: FrameRange, cursor: Long, numFrames: Long): FrameRange                               // one screen on
}
internal object Selections {
    fun dragged(from: Long, to: Long, numFrames: Long, minFrames: Long): FrameRange
    fun startMoved(old: FrameRange, to: Long, minFrames: Long): FrameRange                                   // stops at the other grip
    fun endMoved(old: FrameRange, to: Long, numFrames: Long, minFrames: Long): FrameRange
    fun snapped(range: FrameRange, within: Long, numFrames: Long, minFrames: Long): FrameRange               // on release: 8 dp
    fun startHere(old: FrameRange?, cursor: Long, numFrames: Long, minFrames: Long): FrameRange              // screen reader
    fun endHere(old: FrameRange?, cursor: Long, numFrames: Long, minFrames: Long): FrameRange
}
/** Pixels and frames of a waveform of [width] with [margin] on both sides. */
internal class WaveformGeometry(val view: FrameRange, val width: Float, val margin: Float) {
    fun frameAt(x: Float): Long
    fun xOf(frame: Long): Float
    fun columns(peaks: FloatArray, numFrames: Long, count: Int): FloatArray
}
/** 1:23.45, cut and not rounded. */
internal fun editTime(frames: Long, sampleRate: Int): String
```

```kotlin
// Changes in existing classes
class RecordController(/* ... */ editEngine: EditEngine = EditEngine { null }, previewFile: File? = null) {
    val editor: EditController
    // start(): also deletes the preview. record(): nothing while the editor is open (0010: allowed). setTabVisible(false), setForeground(false): also editor.pause()
}
internal fun createRecordController(/* the same two, last, same defaults */): RecordController
class RecordingStore {
    /** A free name for an edited copy of [name], written as "name.wav.saving". commit() and discard() end it, as for a take. */
    fun newEdit(name: String): PendingTake
    // recover(): deletes every ".wav.saving" first, with one log line that gives their number
}
object RecordingNames { fun edited(name: String, taken: Collection<String>): String }
@Composable internal fun SystemBack(onBack: () -> Unit)        // com.muffledduck.app.ui. Phone: activity-compose's BackHandler. PC: nothing
```

- The defaults keep the existing tests unchanged: nothing can be edited, and there is no preview to write or delete. Both apps pass the real ones.
- `RecordingNames.edited`: removes a final " edited" or " edited (n)", adds " edited", then " (2)", " (3)"... and shortens the first part so that the whole
  has at most 60 characters. It never cuts an emoji in two and leaves no space before " edited".
- `open` does nothing during a take. `SystemBack` is called only by the editor's screen, so back on another tab works as today. *(0010: `SystemBack` also holds the first screen of the Edit tab during a take.)*
- **After an edit or undo:** *Trim* shows the whole recording. Otherwise a view of the whole stays whole; any other keeps its start and length within the new
  length, then moves by `showing` to the cursor. Each step remembers its selection, which undo gives back.
- **Gestures** (`Waveform.kt`): one pointer selects after the touch slop, or moves a grip within 24 dp. A second finger ends the selection begun by the first, puts the old
  one back, and zooms and scrolls. The wheel zooms 1.25 times per notch around the pointer. A selection reaches the controller during the drag, `snapped` on release.
- **Log:** opening, saving and previews that fail, without a name. Saving that works: its duration in ms, number of edits.

## Answers to the designer

| Point | Answer |
|---|---|
| 1, playback | Above. Same `write` for both, so the sound is that of the file. Prepared in about 0.05 s for 2 minutes here, 0.5 s assumed on the phone. The end of the selection is the end of the file |
| 2, 30 minutes | 17 MB instead of 350: the sound stays on the disk (ADR 0008) |
| 3, bit-identical | Yes. Untouched samples go through no arithmetic, and `WavAppender` writes 24-bit |
| 4, half-written save | `.wav.saving`, deleted at the next start without a notice |
| 5, microphone | The editor needs nothing from the microphone; the banner follows |
| 6, state | In `EditController`; `SystemBack` for the button |
| 7, closing | On the thread that `Closing` already waits for |

**Differences found, all settled with the designer:**

1. **"Original removed from the folder" does not make *Save* fail.** The file stays open: the save works, and Windows refuses to delete a recording that is being edited.
   Better for the user, and simpler. Only the example in the text changes.
2. **At 30 minutes, an edit, an undo and ▶ after an edit may take several seconds on the phone**, with the buttons disabled, and ▶ needs up to 260 MB of free space, otherwise
   "Cannot be played now." Avoiding it costs the C++ player above, about two tasks. Position: not worth it for takes of a couple of minutes.
3. **A tap outside the selection while playing** goes on after a short silence, under 1 s for 2 minutes, not without a gap. Same cost to avoid.
4. **The cursor moves about 30 times a second while playing** (AC23 asks for 25); at 10 per second it would jump by a tenth of the closest view.
   `PlaybackController.play` takes the period of the position updates: 33 ms from the editor, 100 ms by default, so the list is redrawn as before.
5. **AC19, a fade in the middle of a recording:** the 5 ms that join the full level replace the exact 0. The quietest point is then at most 0.0101 (-40 dB) for the shortest selection, and
   lower for longer ones. "Gain 0" holds at the recording's start and end.

## Tests

| Where | What |
|---|---|
| **Container and `pc-linux`, `pc-windows`**: `PT/edit/`, no drawing | `EditController` with fakes and a test dispatcher: each row of the design's tables, cursor and selection after each edit, ten undos, enabled buttons, pause and call during the preparation, late outcomes after closing, failed preview, failed save then a good one. `Viewport`, `Selections`, `WaveformGeometry` (one loud peak is in a column at every zoom; the frame under the pointer stays within 1 pixel), `editTime`. Names and `.saving` recovery. No name or path in any log line |
| **The same, with the real library**: `PT/edit/NativeEditingTest.kt` | Edits, then preview and save: the two files have the same bytes. The preview of a selection has exactly its frames. The original has the same bytes. 2 minutes: open, edit and preview each under 1 s. Read-only folder: false, no crash |
| **Container and PC CI** | `ClosingTest`: closed during a save, the recording is complete. An engine that hangs: ends within 5.5 s, and `.saving` is gone after `recover()` |
| **`pc-linux` only**: `PT/ui/`, drawing | Microphone off and no banner in the editor, on again elsewhere. Gestures by touch and mouse, wheel, grips, small waveform; labels and the three screen-reader actions; all controls at 1000 × 640 and 360 × 480; resize with an open question; pictures printed in the log |
| **`Android APK` job only** | The Android build, back button, rotation (`StateRestorationTester`), new screenshots, the hashes |
| **`android-emulator`, full runs only** | Real `MediaPlayer`: a file of 0.05 s and one of 1 s made by `NativeEditEngine` play to their end and report it; edit, save, find the file in `filesDir/recordings`, whole app |
| **By hand** | AC15, AC22 and the phone parts of AC3, AC13 and AC25 |

### In the container

- C++: `cmake --build --preset dev --target md_tests_edit && ctest --preset dev -L edit`; the same for `io` and `bridge`.
- Kotlin: build `muffledduck_jni` ([dev log 002-06](../devlog/002-06.md)), then `android/gradlew -p apps/pc --max-workers=1 -Pmd.noGoogle compileKotlin test`. Everything
  in a package `ui` is compiled and **not run**, which is why the logic and its tests are in `edit`.
- The JNI library of the phone can be linked with stubs ([002-05](../devlog/002-05.md)), its Kotlin compiled in a copy of the PC build
  ([002-04](../devlog/002-04.md)), and the screens drawn with the stand-in Compose 1.5.12 ([002-08](../devlog/002-08.md)). None of these replaces CI.
- A branch that changes only `core/`, `io/` or `edit/` does not run `Android APK` (`affected.py`); task 4 changes `bridge/`, so it does.

### Screenshot hashes

Only `record_menu_portrait.png` and `record_menu_landscape.png` may change in `android/app/src/test/screenshots.sha256`; the editor's pictures are added. The procedure is in
[PIPELINE.md](../PIPELINE.md#screenshots-of-the-phone):

1. Push the task branch. `Android APK` fails at **Screenshots are unchanged**, as expected.
2. `gh run view <run> --job <job> --log`: that step prints the hash of every picture. Two changed and the new ones: anything else is a bug to fix, never a hash to copy.
3. The step before prints the pictures in base64: decode the two and the new ones, and look at them.
4. Copy those lines into the file, sorted by name, and push. The job must pass.

A pull request into the feature branch starts no CI run: the push of the branch does.

## Consequences

- No new dependency, no new audio output, no change in either player.
- The two copies of `preview.wav` and the save cost disk writes: 17 MB each for 2 minutes.
- `createRecordController` with its defaults gives an editor that opens nothing: task 7 checks both apps for the real one.
- **Assumptions:** `MediaPlayer` plays a 0.05 s WAV to its end and says so (emulator test); the phone is at most 10 times slower than the container.

## Tasks

Short names as in [ADR 0006](0006-pc-app-build-and-shared-ui.md#tasks). `AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`.

```
1 io ─► 2 edit ─┐
                ├─► 4 bridge and JNI ─────────┐
3 Kotlin logic ─┴─► 5 waveform ─► 6 editor ───┴─► 7 whole app
```

One developer: 1 to 7 in order. Two: 1 and 2 beside 3, then 4 beside 5 and 6. Parallel tasks share no file.

**1 Reading and writing in blocks** (`core`, `io`). Needs nothing.
- Create `core/include/muffledduck/core/ISampleSource.hpp`, `io/include/muffledduck/io/WavReader.hpp`, `io/src/{WavReader.cpp,WavFormat.hpp}`, `tests/io/WavReaderTest.cpp`
- Change `io/src/{WavFile,WavAppender}.cpp`, `io/include/muffledduck/io/WavAppender.hpp`, `core/CMakeLists.txt`, `io/CMakeLists.txt`, `tests/CMakeLists.txt`, `tests/io/WavAppenderTest.cpp`

**2 Edit library** (`edit`). Needs 1.
- Create `edit/CMakeLists.txt`, `edit/include/muffledduck/edit/{EditSession,Peaks}.hpp`, `edit/src/{EditSession,Peaks,TrimLayer,CutLayer,FadeLayer}.cpp` and the headers of the layers,
  `tests/edit/{EditSession,Peaks}Test.cpp`
- Change `CMakeLists.txt`, `tests/CMakeLists.txt`

**3 Editor logic** (Kotlin, nothing drawn). Needs nothing: the native side is a fake.
- Create `S/edit/{EditEngine,EditController,EditState,Viewport,Selections,WaveformGeometry,EditTime}.kt`, `F/fakes/FakeEditing.kt`,
  `PT/edit/{EditController,Viewport,Selections,WaveformGeometry,EditTime,EditedName}Test.kt`
- Change `S/record/{RecordController,PlaybackController,RecordingStore,RecordingNames}.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt`, `AT/record/{RecordController,PlaybackController,RecordingStore,RecordingNames}Test.kt`, `PT/pc/ClosingTest.kt`

**4 Bridge and JNI.** Both apps get the real engine. Needs 2, 3.
- Create `bridge/include/muffledduck/bridge/EditHost.hpp`, `bridge/src/EditHost.cpp`, `bridge/jni/{EditJni.cpp,JniSupport.hpp}`, `S/edit/NativeEditEngine.kt`, `tests/bridge/EditHostTest.cpp`,
  `PT/edit/NativeEditingTest.kt`
- Change `bridge/CMakeLists.txt`, `bridge/jni/JniBridge.cpp`, `apps/pc/native/{CMakeLists.txt,PcJni.cpp}`, `android/app/src/main/cpp/CMakeLists.txt`, `tests/CMakeLists.txt`,
  `A/MuffledDuckApplication.kt`, `P/pc/PcApp.kt`

**5 Waveform.** The two waveforms: drawing, gestures, spoken labels. Needs 3.
- Create `S/ui/edit/{Waveform,Overview}.kt`, `PT/ui/WaveformTest.kt`
- Change `S/ui/Phrases.kt` (all the new texts, also those of task 6)

**6 Editor screen.** Both layouts, **Edit** in the menu, question, back, microphone off, screenshots and hashes. Needs 5.
- Create `S/ui/edit/EditorScreen.kt`, `A/ui/SystemBack.kt`, `P/ui/SystemBack.kt`, `AT/ui/EditorTest.kt`, `PT/ui/EditorScreenTest.kt`
- Change `S/ui/AppShell.kt`, `S/ui/record/{RecordTool,RecordingList}.kt`, `AT/ui/{ScreenshotTest,RecordingDialogsTest}.kt`, `android/app/src/test/screenshots.sha256`

**7 Whole app and documentation.** Needs 4, 6. Ends with a full manual run: `gh workflow run ci.yml --ref <branch>`.
- Create `AD/EditingTest.kt`, `PT/pc/PcEditingTest.kt` (real library: record the test tone, edit, play without speakers, save, close)
- Change `AD/AndroidFilePlayerTest.kt`, `PT/pc/PcWindowTest.kt` (resize), `docs/ARCHITECTURE.md`, `docs/TESTING_ON_PC.md`

| Criterion | Tasks | Criterion | Tasks | Criterion | Tasks | Criterion | Tasks |
|---|---|---|---|---|---|---|---|
| AC1 | 6 | AC11 | 3, 5 | AC21 | 2, 3 | AC31 | 3 |
| AC2 | 3, 6 | AC12 | 3, 5 | AC22 | 4, by hand | AC32 | 3, 7 |
| AC3 | 2, 4, by hand | AC13 | 3, 5, by hand | AC23 | 3, 4, 7 | AC33 | 3, 4 |
| AC4 | 3, 4 | AC14 | 3, 5, by hand | AC24 | 4 | AC34 | 6 |
| AC5 | 3, 6 | AC15 | by hand | AC25 | 3, by hand | AC35 | 6 |
| AC6 | 3, 6 | AC16 | 2, 4 | AC26 | 3, 7 | AC36 | 5, 6 |
| AC7 | 6, 7 | AC17 | 2, 4 | AC27 | 3, 4 | AC37 | 5, 6 |
| AC8 | 6 | AC18 | 2 | AC28 | 3 | | |
| AC9 | 2, 3 | AC19 | 2 | AC29 | 1, 4 | | |
| AC10 | 3 | AC20 | 3, 6 | AC30 | 3, 4 | | |
