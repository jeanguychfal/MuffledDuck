# 0016: Repeat and Volume are edits, Tempo is a number of the track above them, and the shape follows in memory

- **Status:** Proposed
- **Date:** 2026-12-25
- **Feature:** 008-sound-tools
- **Design doc:** [008-sound-tools](../design/008-sound-tools.md)
- **Adds to** [0008](0008-edit-library.md), [0012](0012-tracks-as-data.md), [0014](0014-autotune-in-the-app.md) and 0015 (project folders, merged with 006). Replaces nothing in them

This ADR has the order of everything, Repeat, the project file, the tools in the app, **the [objections](#objections-to-the-design) and the [task list](#tasks)**. [0017](0017-volume-of-sounds.md) finds the sounds and measures them, [0018](0018-tempo-by-splices.md) changes the tempo.

## Context

- Written against `task/006-projects-11` (006 and 007 together), the base of 008.
- A track is plain data; the native side applies its edits while it reads ([0012](0012-tracks-as-data.md)). An edit reads the whole sound again for the waveform: 0.2 s assumed on a phone for 2 minutes. **−** **+** held 10 times a second cannot wait for that.
- A part that is delivered writes project files on the PO's phone. The next part must not make them unreadable.
- The four choices of the design are open: this ADR builds the recommended ones, and says [what another costs](#if-the-po-chooses-otherwise).

## Options

| Question | Chosen | Rejected |
|---|---|---|
| What Repeat and Volume are | **Two more kinds of `Edit`**, in the list of the track | Several tracks or a list of clips on a track: a new model for time, notes, Undo and files. One edit for each copy or sound: 500 sounds reach the limit of 1000 |
| What the tempo is | **A whole number in the track**, hundredths of a percent, applied after the edits | An edit in the list: its frames would change those of every later edit, and each new value would work on the last result |
| The waveform while a tool is used | **Worked out from the peaks in memory** | Reading the file at each tap |
| Where the tools' logic is | **One class for each tool**, which sees the window through an interface, as `ProjectSession` does | In `TracksController`, which has 1200 lines |

## Decision

### The order, and what a time means

```
recording ─► autotune ─► edits, in the order they were made ─► tempo ─► rate of the mix ─► level, start ─► mix
             0013         Trim Cut Fades Repeat Volume          0018      0011
  frame of the recording        frame of the edited sound        time on the time line
```

| Thing | Kept in | After Repeat | After Volume | After a tempo |
|---|---|---|---|---|
| Range of an edit | Frames of the sound that the edits before it leave | Later edits count the copies | Same | **Same frames** |
| Selection | Frames of the edited sound | The part and its copies | Same | Same frames, elsewhere on the time line |
| Corrected note | Frame of the **recording** | One correction, heard and drawn in every copy | Same | Same note, drawn where it is heard |
| Start, cursor, view | Ticks | The start does not move | Same | The start does not move |
| Length, end | Worked out | + copies × every | Same | × 100 / tempo |

AC31 is then true by construction: the tempo never sees which edits were made before or after it. *Save this sound* builds everything in: the notes, edits and tempo of the track are then gone.

### Repeat in C++

`RepeatLayer(below, range, copies, every)`, with `L = end - first`, `h` = 5 ms, `after = below.numFrames() - end`. Its length is `below + copies * every`. Copy `k` (1 to `copies`) starts at `J = first + k * every`. Up to `end` it is `below`; from `end + copies * every` on, what follows.

| | Between two of the parts, at each `J` |
|---|---|
| **No gap** (`every == L`), `first >= h` | For `d` from `-h` to `a - 1`, `a = min(h, after)`: `w = (d + h + 0.5) / (h + a)`, `(1 - w) * below(end + d) + w * below(first + d)`. The blend of `CutLayer`, also at the end of the sound |
| **No gap**, `first < h` | The part before fades to 0 in its last `h`, `(-d - 0.5) / h`. **The copy starts as the sound itself starts**: an attack at frame 0 is not softened |
| **Gap** (`every > L`) | `r = min(h, gap / 2)`. After the part, `r` frames of what follows it, fading out; if there are fewer, the part fades in its last `h`. Before the copy, `r` frames of what precedes it, fading in; if there are fewer, none. Silence between |

- What follows the last copy joins it as it did the part: no joint.
- Checked with a throwaway script on a steady tone, seven cases of the table: exact length, no step above 1.00 times that of the tone.
- **Each layer keeps its joint** (at most 10 ms, read once, at the first read), **`CutLayer` too, which must be changed.** Without it, a joint reads two joints of the layer below, and a file made on purpose with 1000 repeats and cuts would never finish.
- Refused by `EditSession::apply`: a range shorter than `minFrames()`, copies outside 1 to 99, `every < L`, a result over 1860 s.

### The project file

| Content | Version | New lines of a `[track]` |
|---|---|---|
| Nothing new | 1 or 2, byte for byte as today | |
| A Repeat | **3** | `edit=repeat first end copies every` |
| A Volume | **4** | `edit=volume first end gain first end gain …`, gains in hundredths of dB |
| A tempo | **5** | `tempo=10420`, after the edits: hundredths of a percent, once at most, never 10000 |

- **One version for each part**, because each can reach a phone alone: an app with part 1 must call a file with volumes *newer*, not *damaged*. The lowest version that holds the content is written. Files of 006 and 007 open as they did.
- The safety copy has the same lines. *Changes not saved* compares the edits and the tempo.
- **Limits**, checked before anything is used; otherwise the file is *Damaged*:

| What | Limit |
|---|---|
| Repeat | Range of 0.05 s or more (`(rate + 10) / 20` frames) inside the sound; copies 1 to 99; `every` from the length of the range to 1860 s |
| Volume | 1 to 8000 gains for one track, all its edits together; ranges in order, not empty, not overlapping, inside the sound; -3000 to 1800, not 0 |
| `tempo` | 7000 to 15000 |
| Length | **After every edit**, at most 1860 s; at the tempo too. So 99 copies of 99 copies is refused at the second line |
| File | Version 4 or later: 8 MB (8 tracks of 8000 gains and 16000 corrected notes need 4.3). Earlier ones: 4 MB, as today |

- 8000 gains are one **Even out all** of the 7440 sounds that fit in 31 minutes, or 160 of 50 sounds. At the limit, or at 1000 edits, the tool is disabled.
- `EditedTime.pieces` can now give 37 000 pieces. `NoteBars.of` compares each with every note: it must find the notes of a piece by bisection.

### Tools in the app

- `Tool { Autotune, Repeat, Volume, Tempo }`, one open at a time: `TracksState.tool`. `autotuneOpen` becomes `tool == Tool.Autotune`.
- **Commands while a tool other than Autotune is open.** Those of the tool, `play`, `pause`, `show`, `setOnly`, `save`, `export` and the dialogs leave it open. `choose` leaves Volume and Tempo open, for the new track, and closes Repeat. `select`, `removeSelection` and `tap` belong to Volume; they close Repeat (`tap` only outside the copies); in Tempo only `tap` works. **Any other command closes the tool, then does its work.** A take keeps it, disabled.
- **Undo steps.** `Step.use: Any?` replaces `held` and `switched`: a step whose `use` is not null and equal to that of the last step adds nothing, and if the tracks are then those before that step, the step goes. Uses: a held button and its track; the switch of an autotune; one opening of Repeat; Volume and its range; one held tempo button or slider.
- **Repeat.** The tool keeps the track and its peaks as they were when it opened. `setCopies` and `setEvery` always start from them: one edit, replaced, never stacked. It opens with 1 copy, or 0 without room. **Undo** while it is open closes it; at 0 copies that is all it does.
- **`every` is typed and shown in the time heard**, and kept in frames: `track.frames(ticks)`. The first value is exactly the length of the part.
- **Shapes in memory** (`Shapes.kt`): the peak of a group of 64 frames is the largest of the peaks its frames come from, at most two, so a click never disappears, but may be drawn 64 frames (1.3 ms) early or late. Any edit that reads the file, an Undo or an opening gives the exact shape.
- **Drawing scale:** `min(track.scale, 1 / loudest peak)`, worked out once for each shape. `track.scale` does not change.
- **While a finger drags** a volume or a tempo, the large view, the lane and the navigator draw a preview state made by a pure function; the controller is told at the release, as for a note (0014).

## API

### C++ (`edit`)

```cpp
// edit/include/muffledduck/edit/Edit.hpp (new). FrameRange, EditKind and Edit move here from EditSession.hpp and EditedSound.hpp
enum class EditKind { Trim, Cut, FadeIn, FadeOut, Repeat, Volume };   // Volume: part 2
struct Gain { FrameRange range; float db = 0.0f; };                   // part 2
struct Edit {
    EditKind kind = EditKind::Trim;
    FrameRange range;                 ///< In frames of the sound that the edits before it leave. Volume: from its first gain to the end of its last.
    std::uint32_t copies = 0;         ///< Repeat only.
    std::uint64_t every = 0;          ///< Repeat only: from the start of one copy to that of the next.
    std::vector<Gain> gains{};        ///< Volume only.
};
inline constexpr double kMaxEditedSeconds = 1860.0;                   // bridge::kMaxSoundSeconds becomes this one
// EditSession: `bool apply(const Edit& edit);` beside today's, which calls it. False, and nothing changes: refused.
```

Private: `src/RepeatLayer.{hpp,cpp}`. Same thread and errors as the other layers (0008).

**JNI:** an edit is now `kind, first, end, count`, then `count` numbers: 2 for Repeat (copies, every), 3 for each gain (first, end, hundredths of dB), 0 for the others. Anything else is refused.

### Kotlin (`tracks`, in `shared/`)

```kotlin
enum class EditKind { Trim, Cut, FadeIn, FadeOut, Repeat, Volume }                      // edit/FrameRange.kt
data class Gain(val range: FrameRange, val centibels: Int)                               // hundredths of dB
data class Edit(val kind: EditKind, val range: FrameRange, val copies: Int = 0, val every: Long = 0, val gains: List<Gain> = emptyList())
const val MAX_EDITS = 1000; const val MAX_GAINS = 8000; const val MAX_COPIES = 99        // Track.kt; ProjectText uses them
data class Track(/* last */ val tempo: Int = 10_000)                                     // part 3

// Track.kt. The only places that turn frames of the edited sound into ticks and back. From part 1 on, without the tempo until part 3
fun Track.ticks(frames: Long): Long; fun Track.frames(ticks: Long): Long                 // lengths
fun Track.ticksAt(frame: Long): Long; fun Track.frameAt(ticks: Long): Long               // places, from TrackWaveform.kt

// Shapes.kt. Pure
internal object Shapes {
    fun repeated(peaks: FloatArray, numFrames: Long, edit: Edit): FloatArray
    fun louder(peaks: FloatArray, gains: List<Gain>): FloatArray                         // part 2. A result above 1e6 is 1e6
    fun scale(track: Track, peaks: FloatArray): Float
}

// ToolWindow.kt. What a tool needs of TracksController. Main thread
internal interface ToolWindow {
    val state: TracksState
    /** One step of [use], the new [track] and its peaks. The selection and view are those given. */
    fun change(track: Track, peaks: FloatArray?, selection: FrameRange?, view: FrameRange, use: Any?)
    fun show(state: TracksState)                                                         // no step
    fun pause()
}

// RepeatTool.kt. Main thread, no file
data class RepeatState(val part: FrameRange, val copies: Int, val every: Long, val most: Int)   // most: that fit before 31 minutes
internal class RepeatTool(window: ToolWindow) { fun open(); fun setCopies(copies: Int); fun setEvery(frames: Long); fun close() }

// TracksState: tool: Tool? = null, repeat: RepeatState? = null; canRepeat: Boolean
// TracksController: openRepeat(), setCopies(n), setEvery(ticks), closeTool()
```

`lengthAfter`, `EditedTime.pieces` and `ProjectText` get the new kinds. A Repeat gives the pieces up to `end`, then those of the part once for each copy, then the rest.

### Places that turn time into frames

Task 02 makes them all use the four functions above, without a change in what they do: `Track.end`, `Program.kt` (selection), `Placing.edited` and `latestStart`, `TracksController.timeOf`, `TrackPlayer.endTicks`, `TrackLanes.kt` (`LaneShape`), `TrackWaveform.kt` (snap), `TrackNotes.kt` (`x`, the view), `TracksScreen.kt` (`SecondLine`). Only task 15 then has to add the tempo.

### Screens

`ui/tracks/`: `ToolsMenu.kt` (new), `RepeatPanel.kt`, `VolumePanel.kt`, `TempoPanel.kt` (new, one for each part), and in `TrackWaveform.kt` what is drawn over the waveform and two more `FingerDrag`: `VolumeDrag` and `TempoDrag`. `gestures` does not change. `AsTallAsAll` also measures the new panels.

- **Volume drag:** from inside the selection, more vertical than horizontal past the slop. `round(-dy / 6 dp)` dB. Anything else is the `Drag` of today.
- **Tempo drag:** `tempo = round(tempo0 * (x0 - start) / (x - start))`, `x0` the time where the finger went down, `x` where it is; up to 150% at or before the start. The view does not move while it lasts.

## Tests

| Where | What |
|---|---|
| **`md_tests_edit`** | `RepeatLayer`: every row of the table: length exact, samples of each copy `==` those of the part but for 5 ms at the joints, silence exactly 0; steps at most 1.1 times those of a steady tone of whole periods; blocks of 1, 77, 1000 and backwards `==`; each refusal. **60 levels of Repeat then Cut, each on the joints of the one below: read to the end** (without the kept joint, 2^30 reads) |
| **`PT/tracks/`** | AC3, AC4, AC7 to AC10, `Shapes` against the peaks of the real library (never lower; at most those of the two neighbours), every rule of the tools, `Step.use`, no call of `read` for a copy more |
| **`ProjectTextTest`** | Each version written only when needed; files of 006 and 007 byte for byte; each limit at its edge and one past it; 99 of 99 copies; 10 000 random changes: an answer, no exception. An app that knows version 3 answers *Newer* for 4 and 5 |
| **Real library** | AC5, AC6, AC11: export before and after a save, byte for byte. A graph drawn from memory, then read from the file |
| **`PT/ui/`, Robolectric, screenshots** | AC1, AC2, AC12, and the same for each part. All `tracks_*` pictures with the panel change in task 06 |

## Answers to the designer

| Point | Answer |
|---|---|
| 1. Stretching | [0018](0018-tempo-by-splices.md): our own, no dependency. Up to 5%: as good as the best library tried, by measure. **Nobody has listened yet** |
| 2. Place of the tempo | Last, above the edits. [The places that change](#places-that-turn-time-into-frames) |
| 3. Repeat as one edit | Yes. [The joints](#repeat-in-c); an attack at the start of the sound is not softened |
| 4. Volumes as one edit | Yes, 8000 gains for a track |
| 5. Finding sounds | From the sound, once, when the tool opens ([0017](0017-volume-of-sounds.md)). AC14 and AC15 are right |
| 6. Live | From memory: no file is read. Under 0.3 s is an assumption, not measured |
| 7. Scale | A minimum at drawing. Nothing is saved |
| 8. Project file | Above |
| 9. *Save this sound* at a tempo | AC17 of 006 holds: the saved file has the samples that were heard, rounded to 24 bits once more. `Make.Write` must announce the size at the tempo |
| 10. Too loud | The refusal stays: objection 6 |

**Criteria.** All can be met as written, but AC5, AC22, AC27, AC32 and the waits: objections 1 to 4. By ear only: AC13, AC25, AC36.

## Objections to the design

Each is built as proposed unless the designer or the PO says otherwise.

1. **AC5, a whole sound repeated.** Nothing precedes its first frame, so there is nothing to blend: the part fades out in 5 ms and the copy starts as the sound starts. If the recording starts abruptly, that is heard at each copy. *Proposed:* add "or, for a copy of the start of the sound, 5 ms before it". The alternative, a fade in of 5 ms, costs nothing but softens a drum hit.
2. **AC22, "steady noise alone gives *No sound found*".** Loud steady noise and a long held note differ only by their spectrum. *Proposed:* no sound if everything is under -55 dB; louder steady noise is "One sound, without a pause". The buttons are the same in both cases. Telling noise from music: about one task, with errors.
3. **AC27 and AC32, the extremes.** Under 50 Hz (below a guitar's low string) the pitch is up to 10 cents off at 150%, 6 at 70%. Between 90 and 110% what is heard is within 13 ms of what is drawn, but up to 23 ms at 70 and 150%. *Proposed:* AC27 "from 55 Hz up"; AC32 "within 0.02 second from 90 to 110%, 0.03 beyond".
4. **The wait of ▶ with stretched tracks.** One of 2 minutes: 2 to 5 s on the assumed phone, for a target of 3. **Eight: 15 to 35 s the first time**; then only a track whose edits, autotune or tempo changed is worked out again. *Proposed:* target "5 s for one", and a text on the second line after 1 s, "Preparing the sound…": one flag and one text, in task 18. *If it is too long on the phone:* stretch the tracks on 4 threads, about half a task, 3 to 4 times faster for several tracks, nothing for one.
5. **Even out all on drums** finds each hit that has 0.2 s of quiet around it, and gives a soft hit the volume of an accent: 23 sounds in 17 s of a test pattern. It does what is asked, and Undo takes it back. *Proposed:* say it under "Honest limit". No cost.
6. ***Save this sound* refuses a raised sound that passes the maximum.** With Volume this will be common, and "lower the sound first" undoes the user's work. *Cheaper for the user:* write it turned down by a whole number of dB and raise the level of the track by as much. Same sound, about half a task, impossible when the level would pass +12 dB. The design's refusal is built until someone chooses.
7. **Two parts changed by hand, end to end:** each change takes 0.01 s inside its own part, so the volume goes back to the old one for 0.02 s at the seam. Heard only in a held note. *Proposed:* say it with the step "in the middle of a held note".

## If the PO chooses otherwise

Estimates, in tasks of the size below.

| Choice | Instead of the recommended | What changes |
|---|---|---|
| **A** | Each copy on its own track | No `RepeatLayer`, no new version: one command that adds tracks with a Trim. About 2 tasks instead of 7, but 7 copies at most |
| | Over what follows | One more field in the edit, and a rule for where the last copy ends. Half a task more |
| **B** | The app finds the tempo | 3 to 5 tasks more: a new library that finds beats, errors to correct by hand, and still everything of 0018 |
| | The pitch follows the speed | No 0018: a conversion of rate, with a wider filter to go faster. About 1 task less, no question of quality. The notes of the autotune are then drawn at the wrong height, or moved too |
| **C** | The highest points at one height | The volume of a sound is its peak: about half a task less. The sounds are found in the same way |
| **D** | A third row of buttons | The panel only. No change of cost |

## Consequences

- No new dependency. One new library, `tempo`, and two layers and a meter in `edit`, all without file, thread or screen.
- A project with copies, volumes or a tempo is refused by an older app, by design.
- `TracksController` gets no tool logic.
- **Unknown:** every time on a phone, and the quality on real recordings.

## Tasks

Short names as in [0012](0012-tracks-as-data.md#tasks); `C/` = `tests/`. Each task has its tests and its dev log. All start from a `main` that has 006, but 14, which can start now.

```
Part 1  01 layer ──────┬──────────► 04 JNI ───────┐
        02 data ───────┼─► 03 file ───────────────┼─► 07 whole app ★
                       └─► 05 tool ─► 06 window ──┘
Part 2  08 layer, meter ┬─► 10 JNI ───────────────┐
        09 data, file ──┴─► 11 tool ─► 12 window ─┴─► 13 whole app ★
Part 3  14 tempo, CLI ★ ┬─► 16 JNI ───────────────┐
        15 data, file ──┴─► 17 tool ─► 18 window ─┴─► 19 whole app ★
```

★ = the PO listens or tries it. Each ends a part that can be merged into `main` alone, but 14.

| # | Task | Files | Needs |
|---|---|---|---|
| 01 | `RepeatLayer`, the kept joint | New `edit/include/muffledduck/edit/Edit.hpp`, `edit/src/RepeatLayer.{hpp,cpp}`, `C/edit/RepeatLayerTest.cpp`; `edit/include/muffledduck/edit/{EditSession,EditedSound}.hpp`, `edit/src/{EditSession,EditedSound,CutLayer}.cpp`, `edit/src/CutLayer.hpp`, `edit/CMakeLists.txt`, `C/CMakeLists.txt`, `C/edit/EditSessionTest.cpp`, `bridge/include/muffledduck/bridge/TrackSound.hpp` | |
| 02 | Data: the kind, the four functions of time, shapes, pieces, bisection | New `S/tracks/Shapes.kt`, `PT/tracks/ShapesTest.kt`; `S/edit/FrameRange.kt`, `S/tracks/{Track,Placing,Program,EditedTime,NoteBars,TrackPlayer}.kt`, `S/tracks/TracksController.kt` (`when`, `timeOf`), `S/ui/tracks/{TrackWaveform,TrackLanes,TrackNotes,TracksScreen}.kt` (only time) and their tests | |
| 03 | Project file, version 3 | `S/projects/ProjectText.kt`, `PT/projects/{ProjectTextTest,NativeProjectsTest}.kt` | 02; its test with the real library waits for 04 |
| 04 | JNI, with the real library | `bridge/jni/TrackJni.cpp`, `S/tracks/NativeTrackEngine.kt`, `C/bridge/{TrackSound,MixWriter}Test.cpp`, `PT/tracks/NativeTracksTest.kt` | 01, 02 |
| 05 | Repeat tool, `Tool`, `Step.use` | New `S/tracks/{ToolWindow,RepeatTool}.kt`, `PT/tracks/RepeatToolTest.kt`; `S/tracks/{TracksController,TracksState,TrackHistory,ProjectWork}.kt`, `F/fakes/FakeTracks.kt`, `PT/tracks/{TrackHistory,TracksController,AutotuneController}Test.kt` | 02 |
| 06 | Window: Tools, Repeat, all texts of part 1 | New `S/ui/tracks/{ToolsMenu,RepeatPanel}.kt`, `PT/ui/RepeatPanelTest.kt`; `S/ui/tracks/{TrackPanel,TracksScreen,TrackWaveform,WaveShape,TrackDialogs}.kt`, `S/ui/Phrases.kt`, `PT/ui/*`, `AT/ui/{Tracks,Autotune,Screenshot}Test.kt`, `screenshots.sha256` | 05 |
| 07 | Both apps, whole-app tests, documents | `PT/pc/PcTracksTest.kt`, `AD/TracksTest.kt`, `docs/TESTING_ON_PC.md` | 03, 04, 06 |
| 08 | `GainLayer`, `LoudnessMeter` ([0017](0017-volume-of-sounds.md)) | New `edit/src/GainLayer.{hpp,cpp}`, `edit/include/muffledduck/edit/LoudnessMeter.hpp`, `edit/src/LoudnessMeter.cpp`, `C/edit/{GainLayer,LoudnessMeter}Test.cpp`; `edit/include/muffledduck/edit/Edit.hpp`, `edit/src/EditSession.cpp`, both `CMakeLists.txt` | 07 |
| 09 | Data: gains, shapes, `SoundFinder`; file, version 4 | New `S/tracks/{Loudness,SoundFinder}.kt`, `PT/tracks/SoundFinderTest.kt`; `S/edit/FrameRange.kt`, `S/tracks/{Track,Shapes,EditedTime,TrackEngine,TracksController}.kt` (`when` only in the last), `S/projects/ProjectText.kt`, `F/fakes/FakeTracks.kt`, tests | 07 |
| 10 | JNI: gains, `readLoudness` | `bridge/include/muffledduck/bridge/TrackSound.hpp`, `bridge/src/TrackSound.cpp`, `bridge/jni/TrackJni.cpp`, `S/tracks/NativeTrackEngine.kt`, `C/bridge/TrackSoundTest.cpp`, new `PT/tracks/NativeVolumeTest.kt` | 08, 09 |
| 11 | Volume tool | New `S/tracks/VolumeTool.kt`, `PT/tracks/VolumeToolTest.kt`; `S/tracks/{TracksController,TracksState}.kt` | 09 |
| 12 | Window: Volume | New `S/ui/tracks/{VolumePanel,VolumeDrag}.kt`, `PT/ui/VolumePanelTest.kt`; the files of 06 | 11 |
| 13 | Both apps | As 07 | 10, 12 |
| 14 | `TempoSource`, and `muffledduck stretch in.wav out.wav 97.5` ([0018](0018-tempo-by-splices.md)) | New `tempo/`, `C/tempo/TempoSourceTest.cpp`, `apps/cli/StretchCommand.cpp`; `CMakeLists.txt`, `C/CMakeLists.txt`, `apps/cli/{CMakeLists.txt,Commands.hpp,main.cpp}` | Nothing. **Beside part 1** |
| 15 | Data: `Track.tempo`, time; file, version 5 | `S/tracks/{Track,TimeLine,Placing,Program,TrackEngine,TrackPlayer,TracksState,ProjectWork,ProjectFiles,ProjectSession}.kt`, `S/projects/{ProjectDocument,ProjectText}.kt`, tests | 13 |
| 16 | `MixWriter`, JNI, the kept splices | `bridge/{include/muffledduck/bridge,src}/MixWriter.*`, `bridge/jni/TrackJni.cpp`, `bridge/CMakeLists.txt`, `S/tracks/NativeTrackEngine.kt`, `C/bridge/MixWriterTest.cpp`, new `PT/tracks/NativeTempoTest.kt` | 14, 15 |
| 17 | Tempo tool | New `S/tracks/TempoTool.kt`, `PT/tracks/TempoToolTest.kt`; `S/tracks/{TracksController,TracksState}.kt` | 15 |
| 18 | Window: Tempo | New `S/ui/tracks/{TempoPanel,TempoDrag}.kt`, `PT/ui/TempoPanelTest.kt`; the files of 06, `S/ui/tracks/TrackLanes.kt` | 17 |
| 19 | Both apps | As 07 | 16, 18 |

- **In parallel, no shared file:** 01, 02 and 14 (01 and 14 both add lines to `C/CMakeLists.txt`: merge 14 second); then 03, 04 and 05; 04 beside 06; 08 beside 09; 10 beside 11 or 12; 16 beside 17 or 18.
- **One developer:** in order, with 14 moved before 07, so that the PO can listen while part 1 is built.
- `docs/ARCHITECTURE.md` is updated by the architect once these ADRs are accepted.
