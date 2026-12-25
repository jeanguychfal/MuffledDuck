# 0016: Repeat and Volume are edits, Tempo is a number of the track above them, and the shape follows in memory

- **Status:** Accepted by the PO on 2026-12-25
- **Date:** 2026-12-25
- **Feature:** 008-sound-tools
- **Design doc:** [008-sound-tools](../design/008-sound-tools.md)
- **Adds to** [0008](0008-edit-library.md), [0012](0012-tracks-as-data.md), [0014](0014-autotune-in-the-app.md) and 0015 (project folders, merged with 006). Replaces nothing in them

This ADR has the order of everything, Repeat, the project file, the tools in the app, **the [objections](#objections-to-the-design) and the [task list](#tasks)**. [0017](0017-volume-of-sounds.md) finds the sounds and measures them, [0018](0018-tempo-by-splices.md) changes the tempo, [0019](0019-automatic-tempo.md) finds it (**Match**, part 4).

## Context

- Written against `task/006-projects-11` (006 and 007 together), the base of 008.
- A track is plain data; the native side applies its edits while it reads ([0012](0012-tracks-as-data.md)). An edit reads the whole sound again for the waveform: 0.2 s assumed on a phone for 2 minutes. **−** **+** held 10 times a second cannot wait for that.
- A part that is delivered writes project files on the PO's phone. The next part must not make them unreadable.
- Three choices of the design are open (A, C, D): this ADR builds the recommended ones, and says [what another costs](#if-the-po-chooses-otherwise).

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

At each `J`, with `gap = every - L`, `a = min(h, after)`, `b = min(h, first)`, and `d` counted from `J`: the part goes on for `a` frames past its end, `out(d) = below(end + gap + d)` for `d < a - gap`, and the copy begins `b` frames early, `in(d) = below(first + d)` for `d >= -b`. They share `n = a + b - gap` frames (`n <= 0`: none).

| | Around each `J` |
|---|---|
| **`first == 0`** | `out` fades to 0 in the `h` frames that end at `e = min(a - gap, 0)`: `(e - d - 0.5) / h`. Silence from `e` to `J`. **The copy starts as the sound itself starts**: an attack at frame 0 is not softened |
| **`first > 0`, `n >= h`** (no gap, or a short one) | For `d` from `-b` to `a - gap - 1`: `w = (d + b + 0.5) / n`, `(1 - w) * out(d) + w * in(d)`. With no gap, the blend of `CutLayer` |
| **`first > 0`, `n < h`** | `out` fades to 0 in its last `h` frames, those that end at `a - gap`; `in` fades in over its first `h`, from `-b`. Where both are, they are added; where neither is, silence |

- So a fade never takes less than 5 ms, whatever the gap and wherever the part is, and never reaches more than 5 ms into the part or the copy, nor more than 5 ms into the gap from each side: AC5 and AC6 hold as written.
- What follows the last copy joins it as it did the part: no joint.
- **Corrected after the review of task 01.** The first table shared a short gap in two (`r = gap / 2`) and started a copy without a fade when `0 < first < h`. Both clicked: on a tone of 220 Hz a gap of 1 frame gave a step 34.7 times that of the tone, and `first` = 25 or 125 gave 15.9 times at 480 Hz. The corrected table gives 1.0 for the same cases.
- Checked with a throwaway script: 4 rates from 8 to 192 kHz, tones of 110 to 1000 Hz at three phases, whole periods or not, gaps of 0 to more than 10 ms, `first` and `after` from 0 to 15 ms. The largest step, in times that of the tone: 1.30 at 110 Hz, 1.14 at 220 Hz, 1.07 at 480 Hz (a fade of 5 ms has its own slope, which counts more on a low tone). The joint is never louder than the tone.
- **No snap in the tool.** The time shown is rounded to 0.01 s, so typing 2.00 for a part of 95 999 frames gives a gap of 1 frame. That gap is now a blend like any other, 1 frame late, and `every` stays what was asked, from the tool or from a project file.
- Known limit: a part that starts within 5 ms of the start of the sound, but not at frame 0, has the first 5 ms of its copies faded in. An attack there is softened; selected from frame 0, it is not.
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
- **Commands while a tool other than Autotune is open:**

| Command | Repeat | Volume | Tempo |
|---|---|---|---|
| Those of the tool, `play`, `pause`, `show`, `setOnly`, `save`, `export`, the dialogs | Open | Open | Open |
| `match`, `setReference` (part 4) | Not offered | Not offered | Open |
| `choose` | Closes | Open, for the new track | Open, for the new track |
| `moveTo`, `nudge`, `startHere`, level, mute, of any track | Closes | **Open** | **Open** |
| `undo` | Closes | **Open** | **Open**, for the track that is then chosen; the selection of the step is not taken |
| `select`, `removeSelection` | Closes | Open | Does nothing |
| `tap` | Closes, but on the copies | Open | Open: the cursor |
| *Save this sound*, once done | Closes | Open, as an opening | Open, at 100% |
| Anything else: Trim, Cut, fades, a track added or removed | Closes, then does its work | The same | The same |

  Volume and Tempo keep nothing of the start, level or track order, so nothing needs to be worked out again. If no track is left, the tool closes. A take keeps it, disabled.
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
internal class Changed(val track: Track, val peaks: FloatArray?)                         // null: the same shape
internal interface ToolWindow {
    val state: TracksState
    /** One step of [use], for all the [changed] tracks together. The selection and view are those given. */
    fun change(changed: List<Changed>, selection: FrameRange?, view: FrameRange, use: Any?)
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

### Save this sound, turned down

Part 2, task 20. **It changes AC17 and AC20 of 006:** what is heard is the same, but the level of the track is no longer, and a sound above the maximum is refused only when the level cannot follow.

1. `ProjectSession.made` writes the track alone at 0 dB, as today. If `turnedDownDb` is 0, nothing changes.
2. Otherwise `n = ceil(turnedDownDb)`, 1 or more. If `level + n > 12`: `TooLoud`, as today, and nothing changes.
3. It writes the file again with `levelDb = -n`. Its peak is then at most 0.99, so it is not turned down again.
4. `request.document` runs once the sounds are written: the track gets the level `level + n` there, and `ProjectWork.afterSave` gives the same to the window. The step pushed before holds the old track, so **Undo** takes back both.
5. `TracksState.raisedByDb = n`: "Saved in *Jam*. Level raised by 4 dB, to sound the same."

- **Precision:** the 24-bit rounding of the file is multiplied by the level, at most +12 dB as today. So the 4 steps of AC17 hold.
- **Cost:** half a task, and a second writing, only for a sound that is too loud: the time of a save twice. With a tempo, the splices are kept from the first.

```kotlin
// ProjectWork.request(…, raisedByDb: () -> Int = { 0 })     // read by the document, after the sounds are written
// ProjectSession: private fun made(track: Track, target: File): Pair<Made, Int>     // audio-control
```

### The second line

The first that applies is shown: a take · opening, saving, exporting · an error · **"Preparing the sound… 40%"** · "Finding the sounds…", "Finding the beats… 40%", or the notes · what was saved or exported, until the next action · the text of the open tool · today's others.

### Places that turn time into frames

Task 02 makes them all use the four functions above, without a change in what they do: `Track.end`, `Program.kt` (selection), `Placing.edited` and `latestStart`, `TracksController.timeOf`, `TrackPlayer.endTicks`, `TrackLanes.kt` (`LaneShape`), `TrackWaveform.kt` (snap), `TrackNotes.kt` (`x`, the view), `TracksScreen.kt` (`SecondLine`). Only task 15 then has to add the tempo.

### Screens

`ui/tracks/`: `ToolsMenu.kt` (new), `RepeatPanel.kt`, `VolumePanel.kt`, `TempoPanel.kt` (new, one for each part), and in `TrackWaveform.kt` what is drawn over the waveform and two more `FingerDrag`: `VolumeDrag` and `TempoDrag`. `gestures` does not change. `AsTallAsAll` also measures the new panels.

- **Volume drag:** from inside the selection, more vertical than horizontal past the slop. `round(-dy / 6 dp)` dB. Anything else is the `Drag` of today.
- **Tempo drag:** `tempo = round(tempo0 * (x0 - start) / (x - start))`, `x0` the time where the finger went down, `x` where it is; up to 150% at or before the start. The view does not move while it lasts. **The dotted line of AC37:** `TempoDrag` gives the time it holds, `TracksScreen` keeps it, `TrackWaveform` and `TrackLanes` draw it, and it is null after the release or a drag given up. `TempoDrag` also takes the places it can hold and those it sticks to: two lists, empty until part 4.

## Tests

| Where | What |
|---|---|
| **`md_tests_edit`** | `RepeatLayer`: every row of the table: length exact, samples of each copy `==` those of the part but for 5 ms at the joints, silence exactly 0; steps at most 1.1 times those of a steady tone of whole periods; **steps at most 1.2 times those of a 220 Hz tone, at 48 and 44.1 kHz, joined at its peak and at half a period, for gaps of 0, 1, 2, 4, 20, 48, 96, `h - 1`, `h`, `2h - 1`, `2h` and 7000 frames, each with `first` = 0, 1, 25, 125, `h - 1`, `h` and `after` = 0, `h / 2`, `h`** (for `first` = 0, the step onto frame 0 itself is left out; task 04); blocks of 1, 77, 1000 and backwards `==`; each refusal. **60 levels of Repeat then Cut, each on the joints of the one below: read to the end** (without the kept joint, 2^30 reads) |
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
| 10. Too loud | Turned down, and the level raised: [below](#save-this-sound-turned-down) |

**Criteria.** All those of the second round can be met as written. [The task list](#tasks) says which task covers each. By ear only: AC13, AC25, AC36, and the verdict before AC26.

**The four points of the second round:**

| Point | Answer |
|---|---|
| 1. The 23 ms | **The designer is right: it was time in the recording**, 33 ms heard at 70%. It was also not the worst place. One rule added to the plan now keeps 12.6 ms of the recording everywhere: 18 ms heard at 70%, 14 at 90%, 8 at 150% ([0018](0018-tempo-by-splices.md#measured)). **AC32 holds as written, with room:** 0.05 beyond 90 to 110% could be 0.03 |
| 2. The tool stays open | Changed: [the table](#tools-in-the-app). **Undo** and moving, levelling or muting a track leave Volume and Tempo open. Repeat still closes |
| 3. Before ▶ | Added: [how, and the cost](0018-tempo-by-splices.md#splices-are-prepared-before-). Task 21. A take stops it and never waits for it |
| 4. Eight tracks | Target 20 s. The 4 threads are task 22, built only if the PO's phone needs more |

## Objections to the design

**All seven are settled:** the designer accepted 1, 2, 4, 5 and 7, corrected 3, and chose the alternative of 6. Kept here for the reasons.

1. **AC5, a whole sound repeated.** Nothing precedes its first frame, so there is nothing to blend: the part fades out in 5 ms and the copy starts as the sound starts. If the recording starts abruptly, that is heard at each copy. *Proposed:* add "or, for a copy of the start of the sound, 5 ms before it". The alternative, a fade in of 5 ms, costs nothing but softens a drum hit.
2. **AC22, "steady noise alone gives *No sound found*".** Loud steady noise and a long held note differ only by their spectrum. *Proposed:* no sound if everything is under -55 dB; louder steady noise is "One sound, without a pause". The buttons are the same in both cases. Telling noise from music: about one task, with errors.
3. **AC27 and AC32, the extremes.** Under 50 Hz (below a guitar's low string) the pitch is up to 10 cents off at 150%, 6 at 70%. Between 90 and 110% what is heard is within 13 ms of what is drawn, but up to 23 ms at 70 and 150%. *Proposed:* AC27 "from 55 Hz up"; AC32 "within 0.02 second from 90 to 110%, 0.03 beyond". *Settled:* AC27 so; AC32 with 0.05 beyond. These times were of the recording, not heard: point 1 above.
4. **The wait of ▶ with stretched tracks.** One of 2 minutes: 2 to 5 s on the assumed phone, for a target of 3. **Eight: 15 to 35 s the first time**; then only a track whose edits, autotune or tempo changed is worked out again. *Proposed:* target "5 s for one", and a text on the second line after 1 s, "Preparing the sound…": one flag and one text, in task 18. *If it is too long on the phone:* stretch the tracks on 4 threads, about half a task, 2 to 4 times faster for several tracks, nothing for one. *Settled:* with a percentage; 20 s for eight; tasks 21 and 22.
5. **Even out all on drums** finds each hit that has 0.2 s of quiet around it, and gives a soft hit the volume of an accent: 23 sounds in 17 s of a test pattern. It does what is asked, and Undo takes it back. *Proposed:* say it under "Honest limit". No cost.
6. ***Save this sound* refuses a raised sound that passes the maximum.** With Volume this will be common, and "lower the sound first" undoes the user's work. *Cheaper for the user:* write it turned down by a whole number of dB and raise the level of the track by as much. Same sound, about half a task, impossible when the level would pass +12 dB. *Settled:* this one is built, task 20.
7. **Two parts changed by hand, end to end:** each change takes 0.01 s inside its own part, so the volume goes back to the old one for 0.02 s at the seam. Heard only in a held note. *Proposed:* say it with the step "in the middle of a held note".

## If the PO chooses otherwise

Estimates, in tasks of the size below.

| Choice | Instead of the recommended | What changes |
|---|---|---|
| **A** | Each copy on its own track | No `RepeatLayer`, no new version: one command that adds tracks with a Trim. About 2 tasks instead of 7, but 7 copies at most |
| | Over what follows | One more field in the edit, and a rule for where the last copy ends. Half a task more |
| **B** | *Decided by the PO: by hand and automatically* | [0019](0019-automatic-tempo.md), 6 tasks |
| **C** | The highest points at one height | The volume of a sound is its peak: about half a task less. The sounds are found in the same way |
| **D** | A third row of buttons | The panel only. No change of cost |

## Consequences

- No new dependency. One new library, `tempo`, and two layers and a meter in `edit`, all without file, thread or screen.
- A project with copies, volumes or a tempo is refused by an older app, by design.
- `TracksController` gets no tool logic.
- **Unknown:** every time on a phone, and the quality on real recordings.

## Tasks

**Final: 28 tasks. Part 1: 7. Part 2: 7. Part 3: 7, and 1 only if the phone is too slow. Part 4: 6.** The numbers of the first round are kept; 20 to 22 came with the second, 23 to 28 with part 4. 20 and 22 are half tasks.

Short names as in [0012](0012-tracks-as-data.md#tasks); `C/` = `tests/`. Each task has its tests and its dev log. All start from a `main` that has 006, but 14 and 23, which can start now.

```
Part 1  01 layer ──────┬──────────► 04 JNI ───────┐
        02 data ───────┼─► 03 file ───────────────┼─► 07 whole app ★
                       └─► 05 tool ─► 06 window ──┘
Part 2  08 layer, meter ┬─► 10 JNI ─────────────────┬─► 20 save, level ─► 13 whole app ★
        09 data, file ──┴─► 11 tool ─► 12 window ───┘
Part 3  14 tempo, CLI ★ ─► the PO accepts the sound ─► 16, 17, 18, 21
        15 data, file ──┬─► 16 JNI ───────────┬─► 21 before ▶ ─┐
                        └─► 17 tool ┬─────────┘                ├─► 19 whole app ★ ─► (22 four threads)
                                    └─► 18 window ─────────────┘
Part 4  14 ─► 23 beats, CLI ★ ─► the PO accepts the beats ─► 24
        19 ─► 24 JNI ─► 25 match tool ─► 26 panel ─► 27 lines ─► 28 whole app ★
```

★ = the PO listens or tries it. Parts 1 to 4 can each be merged into `main` alone.

**What each is for**

| # | Task | Library or screen | Criteria | Needs |
|---|---|---|---|---|
| 01 | `RepeatLayer`, the kept joint | `edit` | AC5, AC6; lengths of AC4 | |
| 02 | Data: the kind, the four functions of time, shapes, pieces, bisection | `shared`: `tracks`, time in `ui/tracks` | AC4, AC10 | |
| 03 | Project file, version 3 | `shared`: `projects` | AC11 (file) | 02; its test with the real library waits for 04 |
| 04 | JNI, with the real library; the corrected joints of `RepeatLayer` | `bridge`, `shared`, `edit` | AC5, AC6, AC11 (export), on the real library | 01, 02 |
| 05 | Repeat tool, `Tool`, `Step.use` | `shared`: `tracks` | AC2 (state), AC3, AC4, AC7, AC8, AC9 | 02 |
| 06 | Window: Tools, Repeat, texts of part 1 | **Tracks window**, panel and large view | AC1, AC2, AC3, AC7, AC12 | 05 |
| 07 | Both apps, whole-app tests, documents | `android`, `apps/pc` | AC11, AC12; **AC13 by the PO** | 03, 04, 06 |
| 08 | `GainLayer`, `LoudnessMeter` ([0017](0017-volume-of-sounds.md)) | `edit` | AC19 | 07 |
| 09 | Data: gains, shapes, `SoundFinder`; file, version 4 | `shared`: `tracks`, `projects` | AC14, AC15 (rules), AC22, AC23 (file, order) | 07 |
| 10 | JNI: gains, `readLoudness` | `bridge`, `shared` | AC14, AC15, AC19, AC21 (mix, export), AC22, on the real library | 08, 09 |
| 11 | Volume tool | `shared`: `tracks` | AC15, AC16, AC17, AC23 | 09 |
| 12 | Window: Volume | **Tracks window**, panel and large view | AC17, AC18, AC20, AC22, AC24 | 11 |
| 20 | [*Save this sound* turned down](#save-this-sound-turned-down) | `shared`: `tracks`; second line | AC21 (save); AC17 and AC20 of 006 | 10, 12 |
| 13 | Both apps | `android`, `apps/pc` | AC23, AC24; **AC25 by the PO** | 20 |
| 14 | `TempoSource`, and `muffledduck stretch` ([0018](0018-tempo-by-splices.md)) | New library `tempo`; `apps/cli` | AC26 (length), AC27, AC28, AC32 (distance); **[files for the PO](0018-tempo-by-splices.md#the-po-listens-task-14-before-any-tempo-screen)** | Nothing. **Beside part 1** |
| 15 | Data: `Track.tempo`, time; file, version 5 | `shared`: `tracks`, `projects` | AC26, AC31, AC32 (drawing), AC34 (file) | 13 |
| 16 | `MixWriter`, `SplicePlanner`, JNI, `SplicePlans` | `bridge`, `shared` | AC27 (100%), AC31, AC33, AC34 (export, save) | 14 **accepted by the PO**, 15 |
| 17 | Tempo tool, percentage of the preparation | `shared`: `tracks` | AC29, AC30, AC33, AC34 (steps, percentage) | 14 accepted, 15 |
| 18 | Window: Tempo | **Tracks window**, panel, large view, lanes | AC29, AC30, AC34 (text), AC35, **AC37** | 17 |
| 21 | [`SpliceSearch`](0018-tempo-by-splices.md#splices-are-prepared-before-) | `shared`: `tracks` | The waits of the design | 16, 17 |
| 19 | Both apps | `android`, `apps/pc` | AC34, AC35; **AC36 and the two waits by the PO** | 16, 18, 21 |
| 22 | **Only if eight tracks need more than 20 s in 19:** plans on 4 threads | `bridge` | The wait of eight tracks | 19 |
| 23 | `beat`: rises, beats, match; `muffledduck match` ([0019](0019-automatic-tempo.md)) | New library `beat`; `apps/cli` | AC39, AC42 (60 and 120), AC43, AC44, AC40 (what stays in place), AC48 and AC49 (lines and BPM used); **[files for the PO](0019-automatic-tempo.md#the-trial-together-with-that-of-task-14)** | 14. **Beside part 1** |
| 24 | `RisesFinder`, JNI, `BeatEngine` and its false one | `bridge`, `shared` | AC39, AC43 on files | 23 **accepted by the PO**, 19 |
| 25 | `BeatSearch`, `MatchTool`, `byHand` | `shared`: `tracks` | AC38, AC40, AC41, AC42, AC45, AC46, AC47, AC48 (rule), AC49 (which lines), AC50 | 24 |
| 26 | Window: **Match**, the menu of the reference, all texts of part 4 | **Tracks window**, panel, second line | AC38, AC41, AC45, AC48, AC51 (but the lines) | 25 |
| 27 | Window: lines, holding and sticking, in the list too | **Tracks window**, large view, lanes | AC49, AC51 (lines) | 26 |
| 28 | Both apps | `android`, `apps/pc` | AC50, AC51; **AC52 by the PO** | 27 |

**What each may change**

| # | Files |
|---|---|
| 01 | New `edit/include/muffledduck/edit/Edit.hpp`, `edit/src/RepeatLayer.{hpp,cpp}`, `C/edit/RepeatLayerTest.cpp`; `edit/include/muffledduck/edit/{EditSession,EditedSound}.hpp`, `edit/src/{EditSession,EditedSound,CutLayer}.cpp`, `edit/src/CutLayer.hpp`, `edit/CMakeLists.txt`, `C/CMakeLists.txt`, `C/edit/EditSessionTest.cpp`, `bridge/include/muffledduck/bridge/TrackSound.hpp` |
| 02 | New `S/tracks/Shapes.kt`, `PT/tracks/ShapesTest.kt`; `S/edit/FrameRange.kt`, `S/tracks/{Track,Placing,Program,EditedTime,NoteBars,TrackPlayer}.kt`, `S/tracks/TracksController.kt` (`when`, `timeOf`), `S/ui/tracks/{TrackWaveform,TrackLanes,TrackNotes,TracksScreen}.kt` (only time) and their tests |
| 03 | `S/projects/ProjectText.kt`, `PT/projects/{ProjectTextTest,NativeProjectsTest}.kt` |
| 04 | `edit/src/RepeatLayer.{hpp,cpp}`, `C/edit/RepeatLayerTest.cpp`; `bridge/jni/TrackJni.cpp`, `S/tracks/NativeTrackEngine.kt`, `C/bridge/{TrackSound,MixWriter}Test.cpp`, `PT/tracks/NativeTracksTest.kt`, `PT/projects/NativeProjectsTest.kt` |
| 05 | New `S/tracks/{ToolWindow,RepeatTool}.kt`, `PT/tracks/RepeatToolTest.kt`; `S/tracks/{TracksController,TracksState,TrackHistory,ProjectWork}.kt`, `F/fakes/FakeTracks.kt`, `PT/tracks/{TrackHistory,TracksController,AutotuneController}Test.kt` |
| 06 | New `S/ui/tracks/{ToolsMenu,RepeatPanel}.kt`, `PT/ui/RepeatPanelTest.kt`; `S/ui/tracks/{TrackPanel,TracksScreen,TrackWaveform,WaveShape,TrackDialogs}.kt`, `S/ui/Phrases.kt`, `PT/ui/*`, `AT/ui/{Tracks,Autotune,Screenshot}Test.kt`, `screenshots.sha256` |
| 07 | `PT/pc/PcTracksTest.kt`, `AD/TracksTest.kt`, `docs/TESTING_ON_PC.md` |
| 08 | New `edit/src/GainLayer.{hpp,cpp}`, `edit/include/muffledduck/edit/LoudnessMeter.hpp`, `edit/src/LoudnessMeter.cpp`, `C/edit/{GainLayer,LoudnessMeter}Test.cpp`; `edit/include/muffledduck/edit/Edit.hpp`, `edit/src/EditSession.cpp`, `edit/CMakeLists.txt`, `C/CMakeLists.txt` |
| 09 | New `S/tracks/{Loudness,SoundFinder}.kt`, `PT/tracks/SoundFinderTest.kt`; `S/edit/FrameRange.kt`, `S/tracks/{Track,Shapes,EditedTime,TrackEngine,TracksController}.kt` (`when` only in the last), `S/projects/ProjectText.kt`, `F/fakes/FakeTracks.kt`, `PT/tracks/ShapesTest.kt`, `PT/projects/ProjectTextTest.kt` |
| 10 | `bridge/include/muffledduck/bridge/TrackSound.hpp`, `bridge/src/TrackSound.cpp`, `bridge/jni/TrackJni.cpp`, `S/tracks/{NativeTrackEngine,TrackEngine}.kt`, `C/bridge/TrackSoundTest.cpp`, new `PT/tracks/NativeVolumeTest.kt` |
| 11 | New `S/tracks/VolumeTool.kt`, `PT/tracks/VolumeToolTest.kt`; `S/tracks/{TracksController,TracksState}.kt` |
| 12 | New `S/ui/tracks/{VolumePanel,VolumeDrag}.kt`, `PT/ui/VolumePanelTest.kt`; the files of 06 |
| 20 | `S/tracks/{ProjectSession,ProjectWork,TracksState}.kt`, `S/ui/Phrases.kt`, `S/ui/tracks/TracksScreen.kt`, `PT/tracks/{ProjectWork,ProjectWindow}Test.kt`, `PT/projects/NativeProjectsTest.kt`, `PT/ui/VolumePanelTest.kt` |
| 13 | As 07 |
| 14 | New `tempo/`, `C/tempo/TempoSourceTest.cpp`, `apps/cli/StretchCommand.cpp`; `CMakeLists.txt`, `C/CMakeLists.txt`, `apps/cli/{CMakeLists.txt,Commands.hpp,main.cpp}` |
| 15 | `S/tracks/{Track,TimeLine,Placing,Program,TrackEngine,TrackPlayer,TracksState,ProjectWork,ProjectFiles,ProjectSession}.kt`, `S/projects/{ProjectDocument,ProjectText}.kt`, `F/fakes/FakeTracks.kt`, their tests |
| 16 | New `bridge/include/muffledduck/bridge/SplicePlanner.hpp`, `bridge/src/SplicePlanner.cpp`, `C/bridge/SplicePlannerTest.cpp`, `S/tracks/SplicePlans.kt`, `PT/tracks/NativeTempoTest.kt`; `bridge/{include/muffledduck/bridge,src}/MixWriter.*`, `bridge/jni/TrackJni.cpp`, `bridge/CMakeLists.txt`, `C/CMakeLists.txt`, `S/tracks/NativeTrackEngine.kt`, `C/bridge/MixWriterTest.cpp` |
| 17 | New `S/tracks/TempoTool.kt`, `PT/tracks/TempoToolTest.kt`; `S/tracks/{TracksController,TracksState,TrackPlayer}.kt` |
| 18 | New `S/ui/tracks/{TempoPanel,TempoDrag}.kt`, `PT/ui/TempoPanelTest.kt`; the files of 06, `S/ui/tracks/TrackLanes.kt` |
| 21 | New `S/tracks/SpliceSearch.kt`, `PT/tracks/SpliceSearchTest.kt`; `S/tracks/TracksController.kt`, `PT/tracks/TracksControllerTest.kt` |
| 19 | As 07 |
| 22 | `bridge/src/MixWriter.cpp`, `bridge/include/muffledduck/bridge/MixWriter.hpp`, `bridge/CMakeLists.txt`, `C/bridge/MixWriterTest.cpp` |
| 23 | New `beat/`, `C/beat/{Rises,Beats,Match}Test.cpp`, `apps/cli/MatchCommand.cpp`; `CMakeLists.txt`, `C/CMakeLists.txt`, `apps/cli/{CMakeLists.txt,Commands.hpp,main.cpp}` |
| 24 | New `bridge/include/muffledduck/bridge/RisesFinder.hpp`, `bridge/src/RisesFinder.cpp`, `bridge/jni/BeatJni.cpp`, `C/bridge/RisesFinderTest.cpp`, `S/tracks/{BeatEngine,NativeBeatEngine}.kt`, `F/fakes/FakeBeats.kt`, `PT/tracks/NativeBeatsTest.kt`; `bridge/CMakeLists.txt`, `C/CMakeLists.txt` |
| 25 | New `S/tracks/{BeatSearch,MatchTool}.kt`, `PT/tracks/{BeatSearch,MatchTool}Test.kt`; `S/tracks/{TracksController,TracksState,TrackHistory,TempoTool,ProjectSession,SpliceSearch}.kt`, the places of both apps that make a `TracksController`, `PT/tracks/{TracksController,TrackHistory}Test.kt` |
| 26 | New `S/ui/tracks/MatchRow.kt`, `PT/ui/MatchRowTest.kt`; `S/ui/tracks/{TempoPanel,TracksScreen}.kt`, `S/ui/Phrases.kt`, `PT/ui/*`, `AT/ui/{Tracks,Screenshot}Test.kt`, `screenshots.sha256` |
| 27 | New `S/ui/tracks/BeatLines.kt`, `PT/ui/BeatLinesTest.kt`; `S/ui/tracks/{TempoDrag,TrackWaveform,TrackLanes}.kt`, `S/tracks/Placing.kt`, `PT/tracks/PlacingTest.kt`, `AT/ui/ScreenshotTest.kt`, `screenshots.sha256` |
| 28 | As 07 |

- **New members of `TrackEngine` and `MixWriting`** come with a default body (null, 0) in 09 and 15, so that `NativeTrackEngine` still builds until 10 and 16 write the real ones.
- **In parallel, no shared file:** 01, 02 and 14 (01 and 14 both add lines to `C/CMakeLists.txt`: merge 14 second); then 03, 04 and 05; 04 beside 06; 08 beside 09; 10 beside 11 or 12; 16 beside 17 or 18; 21 beside 18; 23 beside part 1, after 14. **Part 4 is one line after 23:** its tasks build on each other.
- **One developer:** in the order of the first table, with 14 and 23 moved before 07, so that the PO listens to both **in one round** while part 1 is built. 15 does not depend on the verdict, but wait for it: without a tempo it is of no use.
- For every part: the recording's file identical byte for byte, and a log line without a name for each handled error, are tested in 04, 10, 16 and 24.
- `docs/ARCHITECTURE.md` is updated by the architect once these ADRs are accepted.
