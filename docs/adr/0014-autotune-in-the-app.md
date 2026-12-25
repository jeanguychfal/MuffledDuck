# 0014: Autotune is a setting of the track; the app keeps the notes found and decides where each one goes

- **Status:** Accepted by the PM, PO review at delivery
- **Date:** 2026-12-24
- **Feature:** 007-autotune
- **Design doc:** [007-autotune](../design/007-autotune.md)

The app side of [ADR 0013](0013-autotune-sound.md): data, rules, controller, screens. [Objections to the design](#answers-to-the-designer) and the [task list](#tasks) are at the end.

## Context

- A track is plain data, the history is the list of tracks before each step, a `Program` says what is written ([0012](0012-tracks-as-data.md)). `TrackPlayer` writes the preview again when the `Program` differs.
- Finding the notes takes 2 to 3.5 s for 2 minutes on the assumed phone, once. After that, a change costs one writing of the preview.
- Part 1 must be complete before part 2, and part 2 must not redo it.

## Options

| Question | Chosen | Rejected |
|---|---|---|
| What the track holds | **`Autotune`: on, key, strength, A4, corrections placed by time.** What 006 will save | The notes found, or a sound: too large, and tied to a version of the detection |
| Who keeps the notes | **`TracksController`, one `PitchMap` for each recording**, as Kotlin arrays | A native object: handles to release for tracks removed, undone, closed. A file: to delete, to check |
| Who applies key and strength | **Pure Kotlin functions (`NoteRules`).** They give one move for each note; the C++ only moves | In C++: the screen needs the same answers for its bars, so the rules would exist twice |
| Where the search runs | **On the thread of the imports (`Dispatchers.IO`), by steps** | `audio-control`: a take, or the microphone of another tab, would wait for it |
| Interface | **`PitchEngine`, beside `TrackEngine`** | Three more functions in `TrackEngine`, which belongs to another thread |

## Decision

```
TracksController ─┬─ pitchMaps: File → PitchMap         found once for each recording
                  ├─ NoteSearch ─ PitchEngine ─ JNI ─► bridge::PitchFinder        worker thread
                  └─ programOf(tracks, …, pitchMaps) ─ NoteRules.tuning(track.autotune, map) ─► MixPart.tuning ─► TrackEngine.write
```

### The data

- **Fixes are in the data from part 1 on**, always empty until part 2. `NoteRules`, JNI and the C++ handle them from the start.
- A fix holds a frame of the **recording**: the middle of the note, `(marks[first] + marks[end - 1]) / 2`, rounded. It applies to the note that contains this frame, the last fix wins, and one that is in no note is kept and ignored.
- **Life of a map:** it stays while its file is in `used` (tracks, history, picker). So an Undo that brings back a track never searches again, and a second track of the same recording opens at once. Closing the window empties them. A recording without a clear note keeps its map too.
- **Invariant:** a track whose autotune is on has its map. The controller turns it on only after the search. 006 must search when it opens a project.

### The rules (`NoteRules`)

`offset = 12 log2(a4Hz / 440)`, `played = note.midi - offset`: what was played, as a MIDI number in the tuning of the track.

| | `semitones` | `flatten` |
|---|---|---|
| Automatic | `min(1, strength / 50) * (target - played)` | `max(0, (strength - 50) / 50)` |
| Placed by hand on `m` | `m - played` | the same |
| Original | 0 | 0 |

- `target`: the nearest allowed whole number to `played`; the lower one if two are as near. Allowed: `(n - tonic) mod 12` in 0 2 4 5 7 9 11 (Major) or 0 2 3 5 7 8 10 (Minor); all without a key.
- `tuning` gives null if the autotune is null or off, if there is no map, or if every move is 0. **Then the `Program` is equal (`==`) to that of the track without autotune**: AC6 at 0%, AC12.
- Limit of a correction by hand: `round(played) - 5` to `round(played) + 5`.
- `heard(note) = played + semitones`: where the bar is drawn.
- **Clarity:** `None` without a note; `Few` if `clearSeconds < 0.5 * soundSeconds`; otherwise `Good`.

### What happens

*Ready* also means that nothing is being searched. The rest is as in 0012.

| Command | Effect |
|---|---|
| `openAutotune(a4Hz)` | If ready: `autotuneOpen`, the selection is removed, and `cleared` is applied (errors, "Exported", "Too loud"), **in every case, with or without a step**. Then, for a track that never had an autotune: as turning on |
| Turning on, first time for the track | **Map there, with notes:** a step, `Autotune(a4Hz = a4Hz)`. **Map there, `None`:** nothing, no step. **No map:** pause, `cleared`, `finding = 0`, search. At the end: the map is kept, `finding = null`, then as above |
| The search fails | `finding = null`, `SoundGone(name)`, no step, a log line. The panel stays, its switch off |
| `closeAutotune()` | `autotuneOpen = false`. A search is given up; the track is unchanged. Works in any state |
| `setAutotune(on, a4Hz)` | Never had one: turning on, or nothing. Otherwise a *switch* step |
| Several switches | The last step is a switch of the same track: no new step. If the tracks are now those before it, that step is removed. The step of the first turning on is an ordinary one |
| `setKey(key, a4Hz)`, `setStrength(percent)` | A step if the `Autotune` differs. Strength: 0 to 100, rounded to 5 |
| `choose(id)` | The panel stays open. Nothing is searched |
| `undo()` | As today. The panel stays open |
| `leave()` | Nothing during a search: **Done** and the phone's back give it up, and **←** is disabled |
| `setBlocked(true)` (a take) | Also gives up a search. The panel stays open |
| `setForeground(false)`, another tab | The search goes on; playback pauses |
| Window closed | The search is given up, `autotuneOpen` and the maps go |
| `open(recording)` replaces a lone track with nothing to lose | Once the new one is read: as window closed, so its panel is the usual one. If it cannot be read, the old track and its panel stay. A recording that is already a track is only chosen: the panel stays |
| `moveNotes(by)` (part 2) | Nothing if not `notesCanChange`. The chosen notes. From: the fix; or the target if automatic; or `round(played)` if original. `by` is reduced to what the first note to reach its limit allows. 0: nothing. A step, with fixes to these numbers |
| `originalNotes()`, `automaticNotes()` (part 2) | A step: fixes to null, or fixes removed. Nothing if nothing changes, or if not `notesCanChange` |

- While playing, a step restarts the sound as a level does: `playChanged()`. Nothing new in `TrackPlayer`, but that a track alone plays its own file only if its part has no `tuning`.
- A step of autotune keeps the selection, so in part 2 the notes stay chosen, and Undo chooses them again.
- **Peaks and `shapeEdits` do not change:** no `read` for an autotune.
- An outcome that arrives after a `cancel` is recognized by a number and ignored, as in `TrackPlayer`.

### Part 2: the bars

- `EditedTime.pieces`: which parts of the recording are left, and where. Start with one piece, the whole; *Trim* and *Cut* clip, shift and split them; fades change nothing.
- A bar is a note within a piece, in frames of the edited sound. A note cut in two has two bars, a note removed has none. It goes from the frame of the first mark to that of the last, both included: the frames a fix of the note can have.
- **Chosen:** the notes with a bar whose middle is in the selection. Tapping a bar selects its range, made at least `minFrames` long by `Selections.dragged`.
- **What is shown while the panel is open**, for the current track. Two values computed in `TracksState`: `notesShown` (panel open, `autotune` not null, its map there with at least one note) and `notesCanChange` (`notesShown`, `autotune.on` and `ready`).

  | Case | Large view | Panel | Second line, if there is a selection |
  |---|---|---|---|
  | No autotune yet, no clear note, or finding the notes: not `notesShown` | `TrackWaveform` | Part 1, with its switch | Finding the notes, or no clear note, comes first; otherwise the selection |
  | Switch off | `TrackNotes`, bars dimmed, at the height of the pitch played. Taps and drags as on the waveform; no drag moves a note | Part 1, with its switch | The selection |
  | Switch on, no note chosen (also a selection without a note) | `TrackNotes` | Part 1, with its switch | The selection |
  | Switch on, one note chosen or more | `TrackNotes` | The chosen notes | The chosen notes |
- Rows: from `floor(lowest heard or played) - 2` to `ceil(highest) + 2` of the bars in view, at least 8, more added above and below in turn. Without a bar in view: the rows of the whole track; if every note was cut away, 57 to 64. A pitch less than 0.0001 semitone from a row is on it (`NoteMove` holds a Float). Kept from the first touch to the last finger up.
- **Corrections by hand** are written in one place, `NoteBars`: `moved`, `original`, `automatic`. Each gives null if nothing changes for the ear: all the notes already original, or none with a fix. Otherwise the older fixes of these notes go; `moved` and `original` put one for each, at the middle of the whole note, also if a part of it was cut. Fixes of other notes, or in no note, stay.
- A note already past its limit of 5 (A4 changed since) goes no further, and may come back.
- Names: each row if it is 14 dp high or more; otherwise every `ceil(14 dp / height)`-th.
- **A drag on a bar** (or within 24 dp above or below it), past the slop, more vertical than horizontal, moves: `round(-dy / max(row height, 16 dp))` semitones, counted from where it was recognized, sent on release. If that note is not chosen, it is first selected. Any other drag selects; two fingers and the wheel are those of the waveform.
- **Gestures are written once, in `TrackWaveform.kt`.** `Modifier.gestures` keeps the loop (one finger, two fingers, a touch taken away) and is given what makes the drag: `internal interface FingerDrag { move, release, putBack, end }`. `Drag` is the one of the waveform. `NoteDrag` holds a `Drag(grip = null)` and only adds the vertical move and the tap on a bar; choosing the bar under the finger goes through that `Drag`, so that its `putBack` also undoes it.
  `Spoken` takes its tag and a list of actions to put first. `isStill`, `ticksAt` and `frameAt` become `internal`. What the waveform does must not change: its tests pass as they are.

## API

Package `com.muffledduck.app.tracks`, in `shared/`.

```kotlin
// Autotune.kt. Plain data, but PitchMap
data class MusicalKey(val tonic: Int, val minor: Boolean)                      // tonic: 0 = C to 11 = B, concert pitch
data class NoteFix(val frame: Long, val midi: Int?)                            // frame of the recording; null: Original
data class Autotune(val on: Boolean = true, val key: MusicalKey? = null, val strength: Int = 50, val a4Hz: Float = 440f, val fixes: List<NoteFix> = emptyList())
data class FoundNote(val firstMark: Int, val endMark: Int, val midi: Double, val joined: Boolean)
enum class Clarity { None, Few, Good }
/** What was found in a recording, as tune::PitchMap. Never changed. Two are equal only if they are the same object. */
class PitchMap(val sampleRate: Int, val recordedFrames: Long, val marks: DoubleArray, val pitches: FloatArray, val notes: List<FoundNote>,
               val clearSeconds: Double, val soundSeconds: Double) { val clarity: Clarity }
data class NoteMove(val semitones: Float, val flatten: Float)
data class Tuning(val map: PitchMap, val moves: List<NoteMove>)

// NoteRules.kt. Pure functions
internal object NoteRules {
    fun allowed(midi: Int, key: MusicalKey?): Boolean
    fun target(played: Double, key: MusicalKey?): Int
    fun played(note: FoundNote, a4Hz: Float): Double
    fun fixOf(note: FoundNote, map: PitchMap, fixes: List<NoteFix>): NoteFix?
    fun move(note: FoundNote, map: PitchMap, autotune: Autotune): NoteMove
    fun tuning(autotune: Autotune?, map: PitchMap?): Tuning?
}

// PitchEngine.kt. Worker thread
interface PitchEngine { fun open(file: File, sampleRate: Int, recordedFrames: Long): PitchSearch? }        // null: refused, logged
interface PitchSearch {
    fun step(): Int?            // per mille; 1000: done; null: failed, logged
    fun result(): PitchMap      // after 1000
    fun close()                 // always
}
class NativePitchEngine : PitchEngine

// NoteSearch.kt. Main thread; the engine on workDispatcher
internal class NoteSearch(engine: PitchEngine, scope: CoroutineScope, workDispatcher: CoroutineDispatcher, postToMain: (() -> Unit) -> Unit, log: (String) -> Unit) {
    fun start(track: Track, onProgress: (percent: Int) -> Unit, onDone: (PitchMap?) -> Unit)    // null: failed. Progress only when the percentage changes
    fun cancel()                                                                                 // then neither is called
}

// Existing files
data class Track(/* last */ val autotune: Autotune? = null)                    // null: never had one
data class MixPart(/* last */ val tuning: Tuning? = null)
internal fun programOf(tracks: List<Track>, current: Track, only: Boolean, selection: FrameRange?, pitchMaps: Map<File, PitchMap> = emptyMap()): Program?
internal class Step(/* last */ val switched: Boolean = false)
internal class TrackHistory { fun pushSwitch(step: Step, after: List<Track>) }     // the rule of "Several switches"
data class TracksState(/* last */ val pitchMaps: Map<File, PitchMap> = emptyMap(), val autotuneOpen: Boolean = false, val finding: Int? = null) {
    val clarity: Clarity?       // of the current track's recording; null: not searched
    val notesShown: Boolean; val notesCanChange: Boolean        // part 2
}                               // ready: also finding == null. canPlay keeps programOf without the maps: only null or not matters
class TracksController(/* before log */ pitchEngine: PitchEngine, workDispatcher: CoroutineDispatcher) {
    fun openAutotune(a4Hz: Float); fun closeAutotune(); fun setAutotune(on: Boolean, a4Hz: Float); fun setKey(key: MusicalKey?, a4Hz: Float); fun setStrength(percent: Int)
    fun moveNotes(by: Int); fun originalNotes(); fun automaticNotes()          // part 2
}
class RecordController(/* last */ pitchEngine: PitchEngine = NoPitchEngine)    // the same in createRecordController; workDispatcher = importDispatcher

// Part 2. EditedTime.kt, NoteBars.kt. Pure functions
internal data class Piece(val recorded: Long, val first: Long, val length: Long)       // first: in the edited sound
internal object EditedTime { fun pieces(recordedFrames: Long, edits: List<Edit>): List<Piece> }
internal enum class BarKind { Automatic, ByHand, Original }
internal data class NoteBar(val note: Int, val range: FrameRange, val played: Double, val heard: Double, val kind: BarKind)
/** What a move by hand can do. from: note to the MIDI number it is moved from. by: semitones they can all go, always with 0; 0..0 without a note or an autotune. */
internal data class Reach(val from: Map<Int, Int>, val by: IntRange)
internal object NoteBars {
    fun of(track: Track, map: PitchMap): List<NoteBar>                         // in order of time
    fun chosen(bars: List<NoteBar>, selection: FrameRange?): Set<Int>          // notes
    fun rows(bars: List<NoteBar>, view: FrameRange): IntRange                  // view: frames of the edited sound
    fun reach(notes: Set<Int>, track: Track, map: PitchMap): Reach                  // in one pass; `moved` uses it, and the drag once, when it is recognized
    fun moved(notes: Set<Int>, by: Int, track: Track, map: PitchMap): Autotune?     // null: nothing changes
    fun original(notes: Set<Int>, track: Track, map: PitchMap): Autotune?           // the same; both are added by task 11
    fun automatic(notes: Set<Int>, track: Track, map: PitchMap): Autotune?
}
```

- `canEdit()` of `RecordController` is also false during a search.
- **JNI:** 0013. `NativeTrackEngine` flattens `Tuning` into the four arrays.
- **Log**, one line each, no names: `notes found in x ms, notes: n, clear: p%`; a search that failed; a search given up.

### Screens

`com.muffledduck.app.ui.tracks`, in `shared/`.

| File | What |
|---|---|
| `AutotunePanel.kt` (new) | Part 1: switch, key button, Done, slider with its word. Two rows in portrait, a column in landscape. Part 2: the panel of chosen notes, only with the switch on and a note chosen ([table](#part-2-the-bars)) |
| `KeyDialog.kt` (new) | `KeyDialog(key, a4Hz, instrument, onOk: (MusicalKey?) -> Unit, onDismiss)`. `FilterChip`s in `FlowRow`s, content that scrolls. With **All 12 notes**, the chosen note and mode stay in the dialog, disabled |
| `TrackPanel.kt` | **✕** on the first row, no "Start" in portrait, **Autotune** after **Mute** and after **Unselect**. `AsTallAsBoth` also measures the autotune rows |
| `TracksScreen.kt` | The second line; `TrackNotes` if `notesShown`, otherwise `TrackWaveform` (part 2); the key dialog, with its flag in `rememberSaveable` and in `ForgetDialogs`; `SystemBack` closes the panel first |
| `TrackLanes.kt` | " · autotune" after the name, before " · muted", and in the spoken label |
| `TrackNotes.kt` (new, part 2) | The large view with bars: `TrackNotes(state, cursor, onTap, onSelect, onRemoveSelection, onShow, onMove: (Int) -> Unit, onDragged: (Int?) -> Unit, modifier)` |

- **Second line**, the first that applies, as under [States](../design/007-autotune.md#states): a take, opening, an error (`problem`, `cannotOpen`), **finding**, **no clear note**, **the chosen notes** (part 2, also while one is dragged), exported, too loud, the selection, **few clear notes**, the hint. Those in bold only while the panel is open; its hint then replaces the usual one.
- **Enabled:** the panel's controls follow `ready`; the switch is also disabled when `clarity` is `None`, and the key and the slider while there is no autotune or it is off. **Done** is always enabled.
- **Width of the level's slider** at 360 dp, by adding the parts: about 124 dp, for the 110 of AC19. An estimate: the button widths depend on the font, so task 08 measures it.
- **Names of keys:** black keys with both names, as `Note` has them: "C♯/D♭ major" on the button. The written key is `(tonic + transpositionSemitones) mod 12`, in `Phrases.concertHint`.
- A4 and the instrument come from `context.settings`; the screens pass A4 to the controller, which does not know the settings. The dialog shows the A4 of Settings, which **OK** applies.
- `KeepScreenOn` and `PcLoop` also follow `finding != null`: a phone that locks during a long search would slow it.
- Part 2: the bars are computed again only when `edits`, `autotune` or the map change, and only those in view are drawn. The line of the played pitch has one point for each 2 px at most.

## Answers to the designer

| Point of the design | Answer |
|---|---|
| Plain data, corrections placed by time in the recording | Yes, from part 1 on |
| The same notes for both parts | One `PitchMap`. AC24 is true by construction |
| One range for the three sounds, AC3 | **It works on synthetic sounds:** 0.8 cent at worst, 8 notes out of 8. No chips needed |
| 10 s to find the notes, 3 s for a change | 2 to 3.5 s, and 1.2 s, on a phone **assumed** 10 times slower |
| Waits with several tuned tracks | 3 to 5 s for eight tuned tracks of 2 minutes, twice that if too loud. The design promises nothing there |

**Objections.** The designer accepted 1 to 5, now written in the design; 6 asks for nothing. Each is built as proposed unless the PO says otherwise:

1. **AC23, exactly 8 bars.** Two joined notes that were played less than 70 cents apart (0.3 s each; 60 cents for 0.5 s) are found as one: a semitone played 40 cents high, then the next 40 cents low, are 20 cents apart, like one unsteady note. Measured on 8 pairs for each case: 0 found at 50 cents and 0.3 s, all found at 70.
   A pluck or a breath between them always separates them. *Proposed:* "For the three sounds playing a scale of 8 held notes, **each played at least 70 cents from the one before**, exactly 8 bars are drawn." The same goes for AC3 and AC4 with joined notes.
2. **AC23, "on the row of the note that is heard".** Below 50% a note is heard between two rows. *Proposed:* "**at the height of the pitch that is heard**: on a row from 50% up, between two rows below."
3. **AC27, "the held part of the other notes is not changed".** The samples of the notes before are the same; those after, if joined, have the same pitch (0.13 cent) but not the same samples, as their periods start elsewhere. *Proposed:* "The held part of the other notes **keeps its pitch within 2 cents**."
4. **A note held for more than 10 s** is drawn, and corrected, as several notes one after the other. *Proposed,* under "What to expect": "A note longer than 10 seconds is shown in several parts."
5. **"At the same position and level".** The corrected voice was up to 1.2 dB softer when moved by 2 semitones, 1.5 dB by 5. *Proposed:* "with the same level setting".
6. **"Few clear notes" will miss some chords:** D3 A3 D4 F♯4 is taken for one low D, 96% clear. AC16 speaks only of clear notes in less than half of the time, and is met. The "Honest limit" of the design already says it: nothing to change.

All the other criteria can be met as written. AC22 is the only one that says something about real sounds: [what is not proven](0013-autotune-sound.md#what-is-not-proven).

## Tests

| Where | What |
|---|---|
| **`md_tests_tune`, `md_tests_bridge`** | [0013](0013-autotune-sound.md#tests) |
| **`PT/tracks/`, no drawing** | `NoteRules`: AC4 in the 24 keys for every played pitch from D2 to E6 by 5 cents: never outside the scale, never further than another allowed note; 20 cents on each side of C♯4; ties; A4 = 442; all strengths; fixes, their limit, a fix in no note. `TrackHistory`: the switches of AC13. `Program`: equal without a move. `NoteSearch`, `TracksController`: every row of [What happens](#what-happens), the take, late outcomes, two tracks of one recording with one search, no name in the log |
| **The same, real library** | `NativeAutotuneTest`: a melody written to a file, searched, corrected with `programOf`, exported, measured: AC3, AC6, AC7, AC9, AC11, AC12, AC14, AC15; part 2: AC24, AC27 to AC29. A recording deleted or changed during a search. 2 minutes searched in under 5 s and one tuned track written in under 2 s (0.19 and 0.09 measured) |
| **`PT/ui/`, Robolectric, screenshots** | AC1, AC10, AC18, AC19 to AC21, AC25, AC26, AC31, AC32. All `tracks_*` hashes change once, in task 08, when the panel does |
| **By hand** | AC22, AC33 |

`FakePitchEngine`: maps by file, a number of steps, a failure, and it refuses a file that is gone or has another length, as the real one.

## Parts that can be built in parallel

C++ (01 to 03) beside the Kotlin data (04); then the real engine (05), the controller (06) and the key dialog (07) at the same time. In part 2, the commands (11) beside the view (12).

## Consequences

- No new dependency. 006 saves `Autotune` as it is, and searches again when it opens a project.
- Four more arrays cross JNI at each writing: 0.5 MB for each tuned track of 2 minutes, not noticeable. Eight tracks of 31 minutes: 36 MB of Java memory at 200 Hz.
- A new scale is one line in `NoteRules` and one chip.
- **Unknown:** the speed on a phone, and every real sound.

## Tasks

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`, `A/`, `AT/`, `AD/` =
`android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

```
Part 1   01 marks ─► 02 notes ─► 03 moving ─┐
         04 data and rules ─────────────────┼─► 05 real engine ──────────┐
                            ├─► 06 controller ─┐                         │
                            └─► 07 key dialog ─┴─► 08 window ────────────┴─► 09 both apps, documents
Part 2   10 bars ─┬─► 11 commands ─┐
                  └─► 12 view ─────┴─► 13 window ─► 14 whole app, documents
```

One developer: 01 to 14 in order. Two: 01, 02, 03 beside 04, 06, 07; then 05 beside 08. 09, 10, 13 and 14 alone. Tasks that can run together share no file.
Until 09 the search has no real engine in the apps: **Autotune** answers that the sound cannot be read. Part 2 starts when 09 is merged.

**01 Marks** (`tune`, new). Needs nothing. 0013, steps 1 to 4 of "Finding the notes"; "Tests", first two files.
- Create `tune/CMakeLists.txt`, `tune/include/muffledduck/tune/PitchMap.hpp`, `tune/src/{PitchPath,PeriodMarks}.{hpp,cpp}`, `tests/support/{MelodySynth,PitchMeter}.hpp`, `tests/tune/{PitchPath,PeriodMarks}Test.cpp`
- Change `CMakeLists.txt` (after `mix`), `tests/CMakeLists.txt` (`md_tests_tune`, which also sees `tune/src`)
- Tests: the meter on every synthetic sound, within 5 cents; no octave error for 5 vowels, E2 to B♭5; white noise and silence without a mark; marks within 0.5% of a period of the known ones on a steady tone; 80 plucks found, no false attack for voice and sax

**02 Notes** (`tune`). Needs 01. AC16; the notes of AC3, AC5, AC23.
- Create `tune/include/muffledduck/tune/PitchAnalysis.hpp`, `tune/src/{PitchAnalysis,NoteSplitter}.cpp`, `tune/src/NoteSplitter.hpp`, `tests/tune/{PitchAnalysis,NoteSplitter}Test.cpp`
- Change `tune/CMakeLists.txt`, `tests/CMakeLists.txt`
- Tests: the rows of 0013 on the number of notes and on `clearSeconds`; pitch of each note within 3 cents; pairs 50 and 70 cents apart; a tone of 25 s; `step` and `progress`; a sound that starts to fail

**03 Moving** (`tune`). Needs 02. AC3, AC5 to AC8, AC11, AC27, AC28 on the C++ side.
- Create `tune/include/muffledduck/tune/TunedSource.hpp`, `tune/src/TunedSource.cpp`, `tests/tune/TunedSourceTest.cpp`
- Change `tune/CMakeLists.txt`, `tests/CMakeLists.txt`
- Tests: the other rows of 0013; each refusal of the constructor

**04 Data and rules** (Kotlin, nothing drawn). Needs nothing. AC4, AC6 (0%), AC9, AC12, AC13 (history).
- Create `S/tracks/{Autotune,NoteRules,PitchEngine}.kt`, `PT/tracks/NoteRulesTest.kt`
- Change `S/tracks/{Track,TrackEngine,Program,TrackHistory,TrackPlayer}.kt`, `PT/tracks/{Program,TrackHistory,TrackPlayer}Test.kt`
- `PitchEngine.kt` also has `NoPitchEngine`, which refuses everything

**05 Real engine** (`bridge`, JNI, both native libraries). Needs 03, 04. AC3, AC6, AC7, AC9, AC11, AC12, AC14, AC15 with the real library.
- Create `bridge/include/muffledduck/bridge/PitchFinder.hpp`, `bridge/src/PitchFinder.cpp`, `bridge/jni/PitchJni.cpp`, `S/tracks/NativePitchEngine.kt`, `tests/bridge/PitchFinderTest.cpp`, `PT/tracks/NativeAutotuneTest.kt`
- Change `bridge/include/muffledduck/bridge/MixWriter.hpp`, `bridge/src/MixWriter.cpp`, `bridge/jni/TrackJni.cpp`, `bridge/CMakeLists.txt`, `S/tracks/NativeTrackEngine.kt`, `tests/bridge/MixWriterTest.cpp`, `tests/CMakeLists.txt`,
  `apps/pc/native/CMakeLists.txt`, `android/app/src/main/cpp/CMakeLists.txt`
- Break the JNI on purpose to see whether the tests notice ([005-03](../devlog/005-03.md)). Build with GCC, Clang, and MSVC by a run with `scope=pc-windows`

**06 Controller** (Kotlin, nothing drawn). Needs 04. AC1, AC2, AC9, AC13 to AC18, but what is drawn.
- Create `S/tracks/NoteSearch.kt`, `F/fakes/FakePitch.kt`, `PT/tracks/{NoteSearch,AutotuneController}Test.kt`
- Change `S/tracks/{TracksController,TracksState}.kt`, `S/record/RecordController.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt`, `PT/tracks/{TracksController,TracksState,TracksAndTakes}Test.kt`
- A late outcome must arrive after the next opening, or its test passes without the check ([003-03](../devlog/003-03.md))
- Tests: `openAutotune` just after an export and after "Too loud", for a map with notes, `None`, no map, and an autotune already there: both messages are gone. A lone track replaced with the panel open: closed; one that cannot be read, or is already open: the panel stays

**07 Key dialog**, and all the texts of part 1. Needs 04. AC10, AC21.
- Create `S/ui/tracks/KeyDialog.kt`, `PT/ui/KeyDialogTest.kt`
- Change `S/ui/Phrases.kt`

**08 Window.** Needs 06, 07. AC1, AC2, AC10, AC17 to AC21.
- Create `S/ui/tracks/AutotunePanel.kt`, `PT/ui/AutotunePanelTest.kt`, `AT/ui/AutotuneTest.kt`
- Change `S/ui/tracks/{TracksScreen,TrackPanel,TrackLanes}.kt`, `S/ui/AppShell.kt` (screen on), `S/ui/record/RecordingList.kt` (`canEdit` also follows `finding`), `PT/ui/{TracksScreen,TrackLanes}Test.kt`,
  `AT/ui/{Tracks,Screenshot}Test.kt`, `android/app/src/test/screenshots.sha256`
- Look at every picture that changes: only the panel may differ in the existing ones
- Tests: the order of the second line, each case against the next one; "Few clear notes" comes after the selection

**09 Both apps, documents: part 1 is complete.** Needs 05, 08. AC14, AC15, AC17; prepares AC22. Ends with a full manual run of CI.
- Change `A/MuffledDuckApplication.kt`, `P/pc/{PcApp,PcLoop}.kt`, `PT/pc/{PcTracks,PcLoop}Test.kt`, `AD/TracksTest.kt`, `docs/ARCHITECTURE.md`, `docs/ENGINEERING.md` (the namespace), `docs/TESTING_ON_PC.md` (the checks of AC22)
- Whole app, real library: a melody opened, tuned, played, cut, undone, exported; a take during a search; closing during a search

**10 Bars** (Kotlin, nothing drawn). Needs 09. AC23, AC25, AC26 (the limit), AC29.
- Create `S/tracks/{EditedTime,NoteBars}.kt`, `PT/tracks/{EditedTime,NoteBars}Test.kt`
- Change `S/tracks/TracksState.kt`, `PT/tracks/TracksStateTest.kt`: `notesShown`, `notesCanChange`, in every case of the [table](#part-2-the-bars)
- Tests: for ten mixed edits, pieces against the lengths of `FakeTrackEngine`, and against a list of the recording's frames that the test edits itself (the fake has no samples; 11 checks the real ones); a note cut in two, removed, trimmed; the limit of several notes

**11 Commands.** Needs 10. AC24, AC27 to AC30.
- Change `S/tracks/{TracksController,NoteBars}.kt`, `PT/tracks/{AutotuneController,NativeAutotune,NoteBars}Test.kt`
- `NoteBars.original` and `automatic`, sharing with `moved` the frame of a fix and the removal of older ones
- AC29 with the real library also checks `EditedTime.pieces`: after a *Trim* and a *Cut*, without autotune, the samples are those of the pieces, further than 5 ms from each joint
- With the switch off, no autotune, or during a search, the three commands change nothing and make no step

**12 Large view with notes**, and all the texts of part 2. Needs 10. AC23, AC25, AC26, AC31.
- Create `S/ui/tracks/TrackNotes.kt`, `PT/ui/TrackNotesTest.kt`
- Change `S/ui/tracks/TrackWaveform.kt` (only to share its gestures, spoken node, times and cursor, see [the bars](#part-2-the-bars)), `S/tracks/NoteBars.kt` and `PT/tracks/NoteBarsTest.kt` (`reach`), `S/ui/Phrases.kt`
- Count a drag from where it is recognized ([005-12](../devlog/005-12.md))
- Tests, switch off: bars dimmed, a vertical drag on a bar never calls `onMove`, a tap and a sideways drag do what they do on the waveform

**13 Window of part 2.** Needs 11, 12. AC23, AC25, AC30 to AC32.
- Change `S/ui/tracks/{TracksScreen,TrackPanel,AutotunePanel}.kt`, `PT/ui/{AutotunePanel,TracksScreen}Test.kt`, `AT/ui/{Autotune,Screenshot}Test.kt`, `android/app/src/test/screenshots.sha256`
- Tests: the four cases of the [table](#part-2-the-bars), with and without a selection; the name of the chosen note is shown on a track with few clear notes, and after an export

**14 Whole app, documents.** Needs 13. Prepares AC33. Ends with a full manual run of CI.
- Change `PT/pc/PcTracksTest.kt`, `AD/TracksTest.kt`, `docs/ARCHITECTURE.md`, `docs/TESTING_ON_PC.md`
