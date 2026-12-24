# 0012: A track is plain data, no sound stays open, and one controller holds the window

- **Status:** Accepted by the PM, PO review at delivery
- **Date:** 2026-12-24
- **Feature:** 005-mix, second round
- **Design doc:** [005-mix](../design/005-mix.md)
- **Replaces parts of** [0008](0008-edit-library.md), [0009](0009-editor-in-the-app.md), [0010](0010-edit-tab-import.md) and [0011](0011-mix.md): see [what changes](#what-changes-in-earlier-adrs)

The [task list](#tasks) is at the end.

## Context

- The editor (0009) and the mix (0011) are two controllers, two screens and two temporary files. The design makes them one window, with one Undo.
- `edit::EditSession` works out an edit as a layer over the file, and `bridge::MixWriter` sums files. Neither knows the other.
- Project files (006) will save tracks: no edit may exist only as sound, or only in a native object.
- Starts are hundredths of a second (0011). Now they must be exact, across sample rates.

**Measured in the container** (x86-64, 4 cores, clang `-O2`, 3 runs, real `MixWriter`; 48 kHz, mixed = seven sounds at 44.1). **No phone was measured:** the last column assumes one 10 times slower, as 0011.

| 8 sounds of 2 minutes | Fits | Too loud | Phone, assumed |
|---|---|---|---|
| Same rate | 0.12 to 0.13 s | 0.19 to 0.27 s | 1.2 to 2.7 s |
| Mixed rates | 0.37 to 0.49 s | 0.68 to 0.73 s | 4 to 7 s |

- Open a file of 2 minutes, apply 10 edits and compute the peaks: 18 ms. Opening alone: under 0.1 ms.
- 5 edits on each of the 8 sounds do not change the time of the mix measurably. Longest step of 1 s of sound: 6 ms.
- Columns of 8 lanes of 330 columns (Java): 0.7 ms for 2 minutes each, 12 ms for 31 minutes each.

## Options

| Question | Chosen | Rejected |
|---|---|---|
| Where the edits live | **A list in the track, in Kotlin. The native side opens the file, applies the list, does one job and closes** | Native sessions kept open, one per track: handles for removed tracks too, a file lock on Windows, a file that is gone goes unnoticed, and a second copy of what 006 must save. They save under 1 ms |
| Undo | **The list of tracks as it was before each step.** Nothing to reverse: one rule for edits, moves, levels, adds and removals | A command with its inverse for each kind of step |
| Unit of time | **Ticks: 28 224 000 a second.** One frame of every usual rate (8 to 192 kHz), 1 ms and 0.01 s are all whole numbers of ticks | Frames of the mix: its rate changes when a track is added. Seconds in floating point: rounding to explain everywhere |
| Two controllers or one | **One `TracksController`, with the playback in `TrackPlayer` and the rules in pure functions** | Editor and mixer side by side, kept in step: two selections, two cursors, two Undo |
| New or changed classes | **A new `tracks` package beside the old code, then the switch, then the deletion.** The app works after every task | Changing the two controllers in place: broken for several tasks |
| Waiting less for **▶** | **Nothing more.** AC20 fits on the assumption above | See below |

**Ways to wait less, not built:**

- *Read the tracks in parallel* (tried: one thread for each sound, each second): 0.35 to 0.22 s with mixed rates, **no gain at one rate**, the common case, where the time goes to writing.
- *Keep each track converted:* 17 MB of disk each for 2 minutes, worked out again after each edit, and it only helps mixed rates.
- *Play while the file is being written:* the loudest point is not known yet, and neither player reads a file that grows.
- If the check by hand fails on the phone: parallel reading first (about 40 lines in `MixSource`, same samples).

## Decision

```
RecordController ─ tracks: TracksController ─┬─ pure: TimeLine · Placing · TrackHistory · Program
                                             ├─ TrackPlayer ── PlaybackController (the list's), preview.wav
                                             ├─ TrackEngine ── JNI ─┬─ bridge::readTrack ──┐
                                             │                      └─ bridge::MixWriter ──┴─► edit::editedSound ─► io::WavReader
                                             └─ RecordingStore ("name.wav.saving", rename)
EditTool: the window if there are tracks, else the list
```

What is drawn, heard and exported comes from the same `editedSound`, so they cannot differ.

### Time

- Start, cursor, visible part and length are ticks. **A selection and the ranges of the edits are frames of the track's own edited sound**: exact, and independent of its place.
- A start becomes frames of the mix only when it is written: `round(start * rate / 28224000)`.
- The time line is thus "a sound at 28 224 000 Hz": `FrameRange`, `Viewport` and `WaveformGeometry` work on it unchanged.
- **Trim** moves the start by the frames removed before what is kept; so does a **Cut** whose range starts at 0. In ticks this is exact. In the file: the same sample at the mix's rate, within one sample for a converted track (AC11).
- **A track put at the end of another**: checked with 300 000 random cases. No gap and no overlap when the first track has the rate of the mix; at most **one sample** when it is converted, as its length is rounded.
- Texts are rounded to 0.01 s, by `TimeLine.text`. An unusual rate (44101 Hz) is right within one tick.

### Sound

- `MixWriter` gets two things: the edits of each sound, and a range to write. Its steps, its conversion and "too loud" stay those of 0011.
- **What is heard and written** (`Program`):

| Case | Tracks | Rate | Range |
|---|---|---|---|
| Everything | Those not muted | The highest, muted ones included | From the first start to the last end |
| **This track only** (2 tracks or more) | The current one, muted or not | Its own | Its start to its end |
| Either, with a selection (**▶** only) | As above | As above | That stretch of time |

- **▶** without a selection always writes the whole range and seeks in it: it is the exported file, turned down by the same amount, and moving the cursor needs no new file.
- **One track heard, no edits, 0 dB, no selection:** the player gets the recording itself, at once.
- **The preview is written again only if the `Program` differs** (`==`) from the one it holds, or a file has another size. So moving a muted track while playing restarts nothing, and undoing goes back without a counter.

### Nothing stays open

- A file is open only during one job on `audio-control`: reading a shape, a preparation, an export.
- On the PC, a file deleted outside the app is found at the next job: `SoundGone(name)`. `MixWriter` already refuses a file whose rate or length has changed; `readTrack` gives them back and the controller compares.
- `used`, the files that cannot be renamed or deleted, is that of the tracks and of every step of the history. Closing the window empties both.
- **Memory:** the peaks of the tracks shown only, 5.6 MB for 31 minutes at 48 kHz. The history has none: an Undo that brings back a sound reads its shape again (18 ms here, 0.2 s assumed on a phone for 2 minutes).

### What happens

Main thread, unless said otherwise. *Ready* = tracks open, not blocked, not exporting, not busy, no question. If not ready, commands do nothing,
but `pause`, `answer` and, during an edit, `leave`. *Step* = the tracks before are pushed on the history; `exportedAs`, `turnedDownDb`, `problem` and `cannotOpen` are cleared.

| Command | Effect |
|---|---|
| `open(recording)` | Refused while blocked, exporting or busy. The picker closes. **None open:** read it, then one track, everything visible, no step. **It is a track:** that one is current. **One track, nothing to lose:** replaced. **Otherwise:** `question = OpenAnother(recording)` |
| Nothing to lose | One track, and: an empty history, or `tracks` equal to those last exported |
| `leave()`, and `remove()` of the last track | Closes, or `question = Leave`. An edit being worked out also asks |
| `answer(...)` | *Add*: a step, the track is last and current. *Close*: closes, and opens the recording asked for. *Cancel*: nothing changes |
| Closing | Pause; tracks, history, shapes, selection emptied; `preview.wav` deleted |
| `openPicker`, `toggle`, `closePicker` | Pause. At most 8 with those open. Closing cancels an import in progress |
| `addPicked()` | `busy`; on `audio-control`, reads each. One step for all, at 0:00 and 0 dB, the last one current, everything visible. Those that fail go to `cannotOpen`; if all do, no step |
| `imported(recording)` | Picker open: ticked, if there is room. Nothing open: `open`. Otherwise only in the list. A sound with a missing part never comes here (0010) |
| `choose(id)` | Current; the selection goes. Entirely out of view: the view moves to its start |
| `moveTo`, `startHere`, `setLevel`, `setMuted` | If the value differs, a step |
| `nudge(id, by, goesOn)` | The same; `goesOn` (a button still held) joins the last step |
| `apply(kind)` | Pause, `busy`; reads the shape with one edit more. Then a step that holds the selection, the new start ([Time](#time)), the cursor of the design. Fails: `SoundGone` or no change |
| `undo()` | Pause. The tracks of the last step, its track current and in view, its selection. If a shape is missing or of other edits: `busy`, read it. **If it cannot be read, the undo is done all the same**: flat shape and `SoundGone` |
| `select`, `removeSelection` | Pause. The cursor goes to the selection's start. Not a step |
| `tap(ticks)` | Moves the cursor; outside the selection, removes it. While playing: seeks, or starts again if the selection was removed |
| `play()` | The cursor goes to the start of the range if it is outside of it or at its end. `playing` at once, then `TrackPlayer` |
| A step or `setOnly` while playing | `player.changeTo(program)`: nothing if equal; otherwise again in 300 ms from the same time (0011). Nothing left to hear: pause |
| The end | The cursor goes to the start of the range |
| `export(name, only)` | Pause; `exporting`; on `audio-control`: `newExport(name)`, steps to `Done`, `commit`, `list`. Then `exportedAs`, `turnedDownDb`; or `discard` and a problem. Never abandoned |
| `setBlocked(true)` (a take) | Pause, the question closes. An edit, an opening or an export already asked for ends first, and is kept |

- The view keeps its zoom after an edit or a move, and moves only if the cursor of an edit would be outside. While playing it follows the cursor, one screen at a time.
- **An outcome that arrives after the window was closed** is recognized by a number and ignored, as in 0009.
- **PC closing, app killed, `.saving`, free space:** as 0011.

### The import while tracks are open

`ImportController` is blocked by a take only, no longer by an open sound. Its end calls `tracks.imported(...)`. `canEdit()` is: no take, no import,
no export, and nothing being opened or worked out.

### A pause during the silence before the sound: not here

The gap in the backlog of PRODUCT.md **stays in the backlog**. It is not in the controller but in both players: `AndroidFilePlayer` asks for audio focus and listens to the headphones only once a file is open and
plays; `PcFilePlayer` has no output open before that, so it cannot see one disappear. It needs a new call in `FilePlayer`, code on each platform and tests on the emulator: a task of its own.
`TrackPlayer` leaves one place to call it, the start of a preparation.

## API

### C++

```cpp
// edit/include/muffledduck/edit/EditedSound.hpp
namespace muffledduck::edit {
struct Edit { EditKind kind = EditKind::Trim; FrameRange range; };   ///< In frames of the sound that the edits before it leave.
/// `original` with `edits`, the first one first; without edits, `original` itself. Owns it, as the result does.
/// Throws std::invalid_argument: no original, or an edit is refused (as EditSession::apply).
[[nodiscard]] std::unique_ptr<core::ISampleSource> editedSound(std::unique_ptr<core::ISampleSource> original, double sampleRate,
                                                               std::span<const Edit> edits);
}

// bridge/include/muffledduck/bridge/TrackSound.hpp. Blocks on the disk; one job, no state. audio-control thread.
namespace muffledduck::bridge {
inline constexpr double kMaxSoundSeconds = 1860.0;                   // these four were EditHost's
inline constexpr std::uint32_t kMinSampleRate = 8000;
inline constexpr std::uint32_t kMaxSampleRate = 192000;
inline constexpr std::size_t kFramesPerPeak = 64;
struct TrackShape {
    std::uint32_t sampleRate = 0;
    std::uint64_t recordedFrames = 0;   ///< Of the file.
    std::uint64_t numFrames = 0;        ///< Of the edited sound.
    std::uint64_t minFrames = 0;        ///< The shortest selection.
    std::vector<float> peaks;           ///< The loudest of every 64 frames of the edited sound.
};
/// Opens, reads, closes. Throws: WavReader's errors, no sound, over 31 minutes, a rate outside the limits, an edit refused. No path in the
/// messages of its own.
[[nodiscard]] TrackShape readTrack(const std::filesystem::path& file, std::span<const edit::Edit> edits);
}

// bridge/MixWriter.hpp, added
struct Sound { /* as today; numFrames is the file's */ std::vector<edit::Edit> edits; };   // last. Refused: SoundReadError
/// In frames of the mix, without `end`. An end past the last sound means the last sound's.
struct Range { std::uint64_t first = 0; std::uint64_t end = std::numeric_limits<std::uint64_t>::max(); };
MixWriter(std::vector<Sound> sounds, std::uint32_t sampleRate, std::filesystem::path target, bool durable, Range range = {});
// An empty range is known once the files are open: step() then throws std::invalid_argument, which JNI reports as "not written".
```

`bridge/jni/TrackJni.cpp`, for `com.muffledduck.app.tracks.NativeTrackEngine`. `@JvmStatic`, paths as UTF-8 bytes, failures logged by class only. Edits travel as numbers, three for each: kind, first, end.

```kotlin
external fun nativeRead(path: ByteArray, edits: LongArray, facts: LongArray): FloatArray?   // facts, out: rate, recordedFrames, numFrames, minFrames
external fun nativeOpen(paths: Array<ByteArray>, sampleRates: IntArray, recordedFrames: LongArray, edits: Array<LongArray>, starts: LongArray,
                        levelsDb: FloatArray, sampleRate: Int, first: Long, end: Long, target: ByteArray, durable: Boolean): Long
external fun nativeStep(handle: Long): Int; external fun nativeTurnedDownDb(handle: Long): Float; external fun nativeClose(handle: Long)   // codes of MixJni
```

### Kotlin

Package `com.muffledduck.app.tracks`, in `shared/`. `FrameRange`, `EditKind`, `Selections`, `Viewport`, `WaveformGeometry`, `editTime` and the import stay in `edit`.

```kotlin
// TimeLine.kt
const val TICKS_PER_SECOND = 28_224_000
internal object TimeLine {
    const val LONGEST = 1860L * TICKS_PER_SECOND
    fun ticks(frames: Long, sampleRate: Int): Long          // rounded
    fun frames(ticks: Long, sampleRate: Int): Long          // rounded
    fun ofMs(ms: Long): Long; fun ms(ticks: Long): Long
    fun text(ticks: Long): String                           // 1:02.35, rounded
    fun parsed(typed: String): Long?                        // "12.5", "1:02.35", "1:02,35"; null: not a time
}

// Track.kt. Plain data: what 006 will save, but the id and the scale
data class Edit(val kind: EditKind, val range: FrameRange)
data class Track(val id: Int, val recording: Recording, val sampleRate: Int, val recordedFrames: Long, val minFrames: Long, val scale: Float,
                 val edits: List<Edit> = emptyList(), val numFrames: Long = recordedFrames,
                 val start: Long = 0, val levelDb: Int = 0, val muted: Boolean = false) { val end: Long }          // start, end: ticks

// Placing.kt. Pure functions, in ticks
internal object Placing {
    fun placed(track: Track, start: Long): Long             // from 0, and so that it ends at LONGEST at the latest
    fun snapped(track: Track, start: Long, others: List<Track>, cursor: Long, within: Long): Long   // placed, on the nearest of 0, the cursor, starts, ends
    fun edited(track: Track, edit: Edit, numFrames: Long): Track                                    // one edit more, and its new start
    fun whole(tracks: List<Track>): Long                    // the end of the last one; 5/4 of it with several, up to LONGEST; at least 1 s
}

// TrackHistory.kt. Holds no peaks
internal class Step(val tracks: List<Track>, val trackId: Int, val selection: FrameRange?, val held: Boolean = false)   // tracks: before it
internal class TrackHistory {
    val isEmpty: Boolean; val files: Set<File>
    fun push(step: Step, goesOn: Boolean = false)           // goesOn: nothing is added if the last step is held and of the same track
    fun pop(): Step?; fun clear()
}

// TrackEngine.kt. audio-control thread only
class SoundShape(val sampleRate: Int, val recordedFrames: Long, val numFrames: Long, val minFrames: Long, val peaks: FloatArray)
data class MixPart(val file: File, val sampleRate: Int, val recordedFrames: Long, val edits: List<Edit>, val startFrame: Long, val levelDb: Int)
enum class MixStep { More, Done, SoundGone, NotWritten }
interface TrackEngine {
    fun read(file: File, edits: List<Edit>): SoundShape?    // null: cannot be read, or an edit is refused; logged
    fun write(program: Program, target: File, durable: Boolean): MixWriting?                        // null: refused; a "not written"
}
interface MixWriting { fun step(): MixStep; val goneIndex: Int; val turnedDownDb: Float; fun close() }                 // as 0011

// Program.kt. What is heard or exported
data class Program(val parts: List<MixPart>, val sampleRate: Int, val first: Long, val end: Long)    // frames of the mix; end: Long.MAX_VALUE: the last end
internal fun programOf(tracks: List<Track>, current: Track, only: Boolean, selection: FrameRange?): Program?           // null: nothing to hear

// TracksState.kt
const val MAX_TRACKS = 8
sealed interface TracksProblem { data object CannotPlay; data object NotSaved; data class SoundGone(val name: String) }    // each : TracksProblem
sealed interface Question { data object Leave; data class OpenAnother(val recording: Recording, val canAdd: Boolean) }     // each : Question
enum class Answer { Add, Close, Cancel }
data class TracksState(
    val tracks: List<Track> = emptyList(), val currentId: Int? = null, val shapes: Map<Int, FloatArray> = emptyMap(),      // peaks by track
    val selection: FrameRange? = null,                      // frames of the current track's edited sound
    val view: FrameRange = FrameRange(0, 0),                // ticks
    val only: Boolean = false, val playing: Boolean = false, val opening: Boolean = false, val busy: Boolean = false, val exporting: Boolean = false,
    val blocked: Boolean = false, val undoable: Boolean = false,
    val picked: List<Recording>? = null,                    // null: the picker is closed
    val question: Question? = null, val problem: TracksProblem? = null, val cannotOpen: List<String> = emptyList(),
    val exportedAs: String? = null, val turnedDownDb: Int = 0,
) {
    val current: Track?; val whole: Long; val ready: Boolean
    val canTrim: Boolean; val canCut: Boolean; val canFade: Boolean; val canUndo: Boolean      // the rules of EditState
    val canPlay: Boolean; val canExport: Boolean; val canAdd: Boolean
}

/** Created by RecordController, once for the app. Main thread. */
class TracksController(engine: TrackEngine, store: RecordingStore, previewFile: File?, playback: PlaybackController, scope: CoroutineScope,
                       engineDispatcher: CoroutineDispatcher, postToMain: (() -> Unit) -> Unit, log: (String) -> Unit,
                       names: () -> List<String>, cancelImport: () -> Unit, onSaved: (List<Recording>) -> Unit) {
    val state: StateFlow<TracksState>
    val cursor: StateFlow<Long>                             // ticks. Apart: 30 times a second, and only the line and the time follow it
    val used: StateFlow<Set<File>>
    fun open(recording: Recording); fun leave(); fun answer(answer: Answer)
    fun openPicker(); fun toggle(recording: Recording); fun addPicked(); fun closePicker(); fun imported(recording: Recording)
    fun choose(id: Int); fun remove(id: Int)
    fun moveTo(id: Int, start: Long); fun startHere(); fun nudge(id: Int, by: Long, goesOn: Boolean); fun setLevel(id: Int, db: Int); fun setMuted(id: Int, muted: Boolean)
    fun select(range: FrameRange); fun removeSelection(); fun tap(ticks: Long); fun show(view: FrameRange)
    fun apply(kind: EditKind); fun undo()
    fun setOnly(only: Boolean); fun play(); fun pause()
    fun proposedName(only: Boolean): String                 // free now: "Mix", "x edited", "Mix (2)"...
    fun export(name: String, only: Boolean)
    internal fun setBlocked(value: Boolean); internal fun deletePreview()
}

/** The sound of the window: writes the preview, plays it, follows it. Main thread. One at a time. */
internal class TrackPlayer(engine, previewFile, playback, scope, engineDispatcher, postToMain, log, listener: Listener) {
    interface Listener { fun onPosition(ticks: Long); fun onEnded(); fun onStopped(problem: TracksProblem?); fun onTurnedDown(db: Int) }   // onStopped(null): by the system
    fun play(program: Program, from: Long); fun changeTo(program: Program); fun seekTo(ticks: Long); fun pause(); fun close()
}

class RecordingStore { fun newExport(name: String): PendingTake }        // "name.wav.saving"; commit finds a free name if it was taken meanwhile
object RecordingNames { fun forExport(name: String?, others: Collection<String>): String }   // null: "Mix"; otherwise edited(name, others)
class RecordController(/* last */ trackEngine: TrackEngine) { val tracks: TracksController }
```

- `export` and `TrackPlayer` share one function that takes the steps of a `MixWriting` and closes it (`internal fun writeProgram`, in `TrackPlayer.kt`).
- **Log**, one line each, no names: cannot be opened, an edit or a shape that failed, a sound gone, cannot be played, not exported with the free space, exported with ms, tracks, edits and dB.

### Screens

`com.muffledduck.app.ui.tracks`, in `shared/`.

| File | What |
|---|---|
| `WaveShape.kt` | `WaveShape`, `takenAway`, `slop`, moved from `Waveform.kt` |
| `TrackWaveform.kt` | The large view: gestures, grips and actions of `Waveform.kt`; its *x* is ticks, its selection frames |
| `TrackLanes.kt` | The list, from `MixLanes.kt`. The zoom is the view; margins of 24 dp on both sides, the same as the large view (AC3) |
| `Navigator.kt` | Bars and frame, from `Overview.kt` |
| `TracksScreen.kt`, `TrackPanel.kt` | Bar, second line, play row, both layouts; the panel |
| `TrackPicker.kt`, `TrackDialogs.kt` | The picker; Export, the typed time, the two questions |

- **Columns outside the sound:** `WaveformGeometry.columns` accepts a view that starts before 0 or ends after the sound, and gives 0 there. The view in ticks is changed into the track's frames.
- **Drag:** the lane's shape is computed once for the view and one more on each side, then only translated.
- **Zoom:** the 9 shapes are computed again at each change: 0.7 ms here for 8 tracks of 2 minutes, 7 ms assumed on a phone. With 8 tracks of 31 minutes a pinch may be jerky; a second level of peaks would fix it. Not built.
- **A drag in the large view** that covers no sound selects nothing; otherwise it is limited to the sound, then `Selections` as today.
- The cursor's line, the time and the navigator's line are the only readers of `cursor`.
- The export dialog keeps its name and choice in `rememberSaveable`; questions and picker are in the state. So all survive a rotation.
- `KeepScreenOn` and `PcLoop` follow `tracks.state.playing`. `AppShell` pauses `tracks` on another tab.

## Tests

| Where | What |
|---|---|
| **`md_tests_edit`** | `editedSound`: same samples (`==`) as `EditSession` for each kind and for ten mixed edits, at 44.1 and 48 kHz; without edits, the same object; a refused edit throws |
| **`md_tests_bridge`** | `readTrack`: what `EditHostTest` checks today (limits, errors, names, 24-bit, peaks of edits), and the file can be deleted right after. `MixWriter`: an edited sound equals `editedSound` bit for bit at 0 dB; a range equals the same part of the whole, `==`, also in the middle of a fade and of a converted sound; end past the last sound; empty range; an edit refused gives its index; too loud only outside the range: not turned down |
| **`PT/tracks/`, no drawing**, container and PC CI | `TimeLine`, `Placing`, `TrackHistory`, `Program`: all usual rates exact; after *Trim* the start in frames of the mix is exactly later by what was cut, at one rate, and within 1 frame when converted; a chain of 8 tracks end to end without a gap. `TracksController`, `TrackPlayer`: every row of [What happens](#what-happens), and what the four old controller tests check |
| **The same, real library** | `NativeTracksTest`: AC11 with a click found at its sample in the file, AC12, AC24 (preview and export identical, byte for byte), AC25, AC26, a file deleted, 8 tracks of 2 minutes in under 3 s |
| **`PT/ui/`** (PC CI), **Robolectric, screenshots** (`Android APK`) | Gestures, alignment within 1 dp, sizes, labels, rotation. The pictures of the window are made before the switch, and must not change with it |
| **By hand** | AC20, and 003 AC15, AC22 |

No time limit in a C++ test: the dev preset is not optimized.

## Answers to the designer

| Point | Answer |
|---|---|
| Exact starts | Ticks. In place to the sample; [one exception](#time) of at most one sample, after a converted track |
| Edited tracks, a range, one track | `MixWriter` with edits and a range. Preview and export are the same file |
| Sessions, memory, locks, removed tracks | [No session at all](#nothing-stays-open) |
| One history | The list of tracks before each step |
| Import with the window open | Allowed: only a take blocks it |
| Waiting for 8 tracks | Shorter than the design's table, which doubled 0011's: the time does not double. Nothing more is built |
| The pause during the silence | Stays in the backlog, [why](#a-pause-during-the-silence-before-the-sound-not-here) |

**Objections**, each with what is built unless the designer or the PO says otherwise:

1. **AC9, "no gap and no overlap":** up to one sample (0.02 ms) after a *converted* track. Not audible: the conversion itself fades over 16 samples there.
2. **AC19:** a change that is not heard (a muted track, for example) does not interrupt the sound. Better than "every change".
3. **An Undo whose file is gone** is done all the same, with a flat shape and the message. Refusing it would block every step below it.
4. **Large text at 360 dp:** the three buttons of the bar do not fit on one line at 200%. The bar then takes two lines, and the list of tracks gives the height.
5. **"What you hear is what you export"** has one exception: a lone, untouched 32-bit float file louder than the maximum is played by the system as it is, and turned down by Export. Only files copied by hand into the PC's folder can be so.
6. **On the PC, Windows no longer refuses** to delete or rename from outside a recording that is open. The design already has the message for it.
7. **Several recordings that cannot be opened:** one line, with the names separated by commas.

## What changes in earlier ADRs

| ADR | No longer right | Still right |
|---|---|---|
| 0008 | `EditHost`, the file kept open, writing by the editor | What each edit computes, the layers, `EditSession`, the peaks |
| 0009 | `EditController`, `EditorScreen`, saving, the state | The preview through the existing player, `Viewport`, `Selections`, drawing, the procedure of the hashes |
| 0010 | The editor's part of "A take while the editor is open" and the table of "Edit in the menu"; the import blocked by an open sound | The import, the tabs, the pickers, `LocalOpenTool` |
| 0011 | Hundredths, `MixController`, the Kotlin API, the screens, 4 sounds, `mix.wav` | `MixSource`, `ResampledSource`, `MixWriter` and its steps, "too loud", the 300 ms, failures |

## Consequences

- No new dependency, no new library. About 1900 lines of Kotlin in controllers and screens are replaced, and two JNI files become one.
- 006 writes `Track` to a file, and opens it by reading the shapes. Ticks need no version: a time in the file does not depend on a rate.
- Each edit reads the whole sound of its track, as today: seconds on a phone for 31 minutes.
- **Unknown:** the speed on a phone.

## Tasks

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`, `A/`, `AT/`, `AD/` =
`android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

```
08 native sound ──┬─► 10 real engine ─────────────┐
09 track data ────┼─► 11 controller ─┐            │
                  └─► 12 time line ──┴─► 13 window ┴─► 14 switch ─► 15 clean up
```

One developer: 08 to 15 in order. Two: 08 beside 09, then 10 beside 11, then 12 beside whichever of the two is left; 13, 14 and 15 alone. Tasks that run together share no file.
Until 14 the user sees the first round, unchanged. The files of each task are in [its file](../tasks/README.md).
