# 0022: Marks are data of the recording, their lines are worked out in `beat`, and one tempo engine follows a tempo that varies

- **Status:** Accepted by the PO on 2026-12-28. The PO judges the sound of slice 7 once all slices are ready
- **Date:** 2026-12-28
- **Feature:** 010-tempo-marks
- **Design doc:** [010-tempo-marks](../design/010-tempo-marks.md)

## Summary for the Product Owner

- **Ten small pull requests instead of five parts.** The first two already give what you asked for most: see the beats of every track, then mark them by hand and tap **Match**. About 1,300 lines of app code together.
- **Even out works technically.** I built it as a throwaway program: every beat lands within 0.013 s of its place, at the same pitch. **Whether it sounds good, only you can say**, and you can listen before anything else is built: send one take played unevenly.
- **One thing in the design will disappoint:** four marks at the start and one near the end are not enough for the app to count the beats between. It needs a few marks on the way, each further than the last.

## Context

- The PO wants small pull requests, each with its own value. Each one reaches the phone when it is merged.
- Today a track has one tempo (`Track.tempo`). The lines come only from a tap on **Match**.
- CI on a pull request must end within 5 minutes.

**Where the figures come from.** *Measured*: this container (x86-64, clang `-O2`, one thread), throwaway code, sounds played by FluidSynth (FluidR3) at known beats, uneven on purpose. "Waver 2%" is a player whose tempo wanders by about 2%. *Read*: in the code of `main` (dff054d). *Assumed*: neither. **No real take, no phone, and nobody has listened.**

## Answers to the design

### 1. Lines before Match

- **What fills `found`** (read): only `MatchTool.compute()`, after a tap. What the files need, the rises, is already searched as soon as **Tempo** opens.
- **What stops the search** (read): one line of `TracksController.prepare`, which counts playing as "not idle". Nothing else needs it: playing reads a file already written, the search reads the recording, on another thread. **So the search goes on while something plays or is prepared.** A take, a save, an export and an opening still stop it. AC3 holds.
- **Cost** (measured): 0.16 s for the rises of 2 minutes, 0.07 s for the beats. On a phone, assumed 10 times slower: 2 to 3 s a track, about 20 s for eight. The app already logs the real time ("beats searched in … ms").

### 2. What is heard when the button is touched

- The mark is made **when the finger goes down**, not at the release, from the player's position at that instant. The cursor is up to 33 ms old (read), so it is not used.
- **PC** (read): the position counts what was given to the sound card, a few periods of 10 ms early.
- **Phone:** Android's `MediaPlayer` gives the position. That it allows for the delay of Bluetooth is **assumed**: the source of Android could not be reached. The PO checks it by hand in slice 2. If it is late, a fixed correction is a small change.
- **Note starts: not in the first version.** Going to the nearest start within 0.1 s makes marks *worse* on most solos (measured, taps up to 0.05 s off, 24 solos, waver 2%):

| | Mean distance from the beat | Over 0.05 s away |
|---|---|---|
| **As tapped** | 25 ms | 0% |
| Nearest start within 0.05 s | 24 ms | 5% |
| Nearest start within 0.1 s (design) | 28 ms | 12%: sax 1, violin 8, voice 18, flute 19 |

### 3. Lines, count, match, split

All of it is arithmetic on a few numbers: C++, in `beat/`, pure, beside `match`. Kotlin keeps the rules of the window: which tracks change, what is said.

**The count is the weak point** (measured: 4 marks in a row, taps 0.03 s off, then one late mark, steady solos):

| Late mark after | 8 beats | 16 | 32 | 70 | 110 |
|---|---|---|---|---|---|
| Right, from the spacing of the marks | 96% | 81% | 54% | 27% | 16% |
| Right, with the help of the sound | 96% | 85% | 72% | 63% | 58% |

With marks that go further step by step, each at most twice as far as all before and 16 beats at most (measured on beats without sound, 1,500 tracks a row):

| Waver | Sure, and then right | Marks for 110 s, after the first four |
|---|---|---|
| None | 99%, 100% | 14 |
| 2% | 96%, 99.99% | 14 |
| 4% | 78%, 97.6% | 14 |

So the app **says where to mark next**, instead of asking for "a late beat". A steady player can stop as soon as the lines look right. The help of the sound is left out: 70 lines more, and still wrong too often.

**`match` needs one parameter** (010-15): with the marks of a track, the place is a whole number of beats of the reference, as a user marks beats; without them, half beats of a slow reference count too, as before. Given the marks of a track as a `Grid`, today's function puts them on the beats found of a reference (measured: 12 references of drums and guitar, 200 tracks each, up to 15% faster or slower, placed within a fifth of a beat):

| Marks, taps 0.03 s off | Not sure | On a wrong beat | A mark over 0.05 s off |
|---|---|---|---|
| Two, 16 beats apart | 0 | 0 | 0 |
| Four in a row | 0.4% | 0.1% | 7% |
| Four in a row, then four more up to beat 59 | 0 | 0 | 12%, the taps themselves |

With taps 0.01 s off, nothing is wrong, not sure or over 0.05 s. So the first slice with marks can have **Match** too.

**Where to split** (measured, 60 s + 60 s, a mark on every fourth beat, the design's two limits): a steady player who changes by 2% or more is told the right place in 99 to 100% of cases. With a waver of 2%, a change of 2, 4, 6% is placed right in 34, 73, 93%, and 12 to 15% of players who do not change at all are told to split.

### 4. Project file

- **What changes no sample needs no new version.** The app reads a file with keys that it does not know, and counts them in the log (read, and tested by `ProjectTextTest`). So `marks=` and `count=` are extra keys of today's versions.
- **What changes the sound gets a version**, used only by a file that has it, as today: **6 with Even out, 7 with sections**. Two changes for the whole feature, and no unused data.

| Older app | What it does |
|---|---|
| Today's app, a project with marks | Opens it with the same sound. Its marks are lost if it saves |
| Any app older than the version | Refuses: "newer version", as today. Nothing is lost |

- `byHand` stays out of the file, as today: a project opens with every tempo other than 100% as set by hand.

### 5. A tempo that varies along the track

**Feasible, with the splices of 0018.** The straight line `r n` becomes a broken line. A prototype changes about 110 lines of `tempo/` and gives:

| Measured | Result |
|---|---|
| One tempo, against today's library: 4 sounds at 11 tempos | The same samples in all 44 files; its 19 tests pass |
| Distance from the ideal place, at every splice and change of speed. Pieces of 0.3 to 0.8 s, speeds up to 3, 10, 20 and 40% off, 5 sounds, 240 runs | **12.5 ms of the recording at most**, as with one tempo. Heard: 12.9 ms with speeds 3% off, 13.9 with 10%, 17.9 with 40% |
| 106 clicks, up to 147 ms off their lines before | **12.1 ms after**. None lost or doubled |
| A steady note, speeds from 90 to 113% | Under 0.01 cent. Largest step between samples: its own |
| Splices, a player who wavers by 2 to 6% | 1 to 5 a second; 3 to 4 a second at one tempo of 104% |
| Plan and sound for 2 minutes | 0.27 s, against 0.30 at one tempo of 104%. About 13 kB |

So **AC21 is within reach by construction**: 12.5 ms, divided by the speed, is under 0.02 s down to 70%. The CPU and the memory are those of today's tempo.

**What is not known is how it sounds.** Drums are the hard case: the two sides of a splice match by 0.33 on average (0.99 for a sax). **The cheap experiment:** the prototype writes the PO's own uneven take, as played and evened. No screen, no pull request. It answers AC20, and is slice 0.

The prototype, a patch with its command `even.cpp`, is in the Git history as `docs/adr/0022-prototype/` until task 010-10, which replaced it.

**In Kotlin** (read), the time of a frame is worked out in `Track.ticks` and `Track.frames`, but other places assume one tempo: the drawing of the lanes and of the large view, the distance between lines (`TrackBeats.spacing`), `MixPart.heardFrames`, `Placing.tempo`, the length check of `ProjectText`, `ProjectWork` and three places of `ProjectSession` (*Save this sound*, the size of a save).

## Options

| Option | For | Against |
|---|---|---|
| **One `TempoSource` that follows a broken line** | One plan, no joint, same samples as today at one tempo | Changes a library that works: its tests and a comparison with today's samples guard it |
| One `TempoSource` for each piece, joined | No change in `tempo/` | A joint every beat, and up to 12.5 ms off on each side of it: clicks, or fades that blur attacks |
| Signalsmith Stretch (0018) | Phase vocoder | A dependency, slower, and the same open question. It stays the fallback if the PO refuses the sound |

| Option for the marks | Verdict |
|---|---|
| **Frames of the recording**, as the notes corrected by hand (0014) and the lines | Chosen: they follow cuts, copies and tempo with no code |
| Frames of the edited sound | Every edit would have to move them, and Undo to bring them back |

## Decision

1. Marks are frames of the recording, in `Track`. **A mark in a part that is repeated shows in each copy**, and moving it moves it in all.
2. `beat/` turns marks into a `Grid`, the type that `match` and the lines use already.
3. `TempoSource` takes nodes: places of the sound, and where they are heard. Kotlin works them out in one class, `SpeedMap`, used for the drawing and the sound, so that they cannot differ.
4. Ten slices, in the order below.

## API

Not real-time: nothing here runs on the audio thread.

```cpp
// beat/include/muffledduck/beat/Marks.hpp (slice 2). md_beat. Pure, any thread. Seconds of the edited sound
struct MarkedBeats {
    Grid grid;                       ///< steady; beats: the marks and their counts, from 0. period 0: a single mark, no beat found.
                                     ///< One mark on a found beat: the beats found, all moved, steady as they were.
    std::optional<double> unsure;    ///< The middle of the earliest gap in time whose count is not sure.
    std::optional<double> next;      ///< Where a mark helps most. Empty: nowhere, the marks reach the ends.
    double apart = 0;                ///< The largest distance of a mark from its line.
    double slowest = 0, fastest = 0; ///< Beats a minute between two marks next to each other.
};
/// `marks` increase and are not empty. `found`: null without a clear beat. `likely`: the period that two marks alone should
/// come near to: that of the reference at the tempo of the track, or 0.6. Throws std::invalid_argument: marks out of order, likely <= 0.
[[nodiscard]] MarkedBeats beatsOfMarks(std::span<const double> marks, const Grid* found, double likely, double soundSeconds);
[[nodiscard]] std::vector<double> linesAcross(const Grid& grid, double soundSeconds);     ///< To both ends of the sound.

// tempo/TempoSource.hpp (slice 7)
struct Node { std::uint64_t sound = 0; std::uint64_t heard = 0; };                        ///< Frames. Evenly between two.
/// nodes: from {0, 0} to {frames of the sound, frames of the result}, both increasing. Throws std::invalid_argument also: nodes that do
/// not fit the sound, a speed between two outside 70 to 150% by more than one frame of the result (a node is a whole
/// frame). Two nodes whose length is that of a tempo in hundredths of a percent are read as it: that tempo's samples.
TempoSource(std::unique_ptr<core::ISampleSource> sound, std::uint32_t sampleRate, std::vector<Node> nodes, SplicePlan known = {});
// bridge/MixWriter.hpp, last in Sound (slice 7)
std::vector<tempo::Node> nodes{};                                                         ///< Empty: `tempo` alone.

// beat/Split.hpp (slice 10)
[[nodiscard]] std::optional<std::size_t> whereToSplit(std::span<const Beat> marks);       ///< The index of the mark. Empty: nowhere.
```

```kotlin
// Track (slice 2). In order, at most MAX_MARKS = 1000. Slice 7: evening. Slice 9: sections
val marks: List<Long> = emptyList()                              // frames of the recording
val evening: List<EvenPoint> = emptyList()                       // data class EvenPoint(val frame: Long, val evened: Long): frame: of the recording. evened: where it goes, at 100%
// BeatEngine (slice 2). Pure: any thread, the main one too. Null: failed, logged. beats: one grid, what `match` takes.
// Seconds of the edited sound; the lines are frames of the recording, through `pieces`, as in `beats`
fun marked(marks: DoubleArray, found: FoundBeats?, likely: Double, soundSeconds: Double, sampleRate: Int, pieces: List<Piece>): MarkedLines?
class MarkedLines(val beats: FoundBeats, val unsure: Double?, val next: Double?, val apart: Double, val slowest: Double, val fastest: Double)
// BeatSearch (slice 1). Main thread. The beats of a sound with its edits; null: not known yet
fun foundOf(file: File, edits: List<Edit>): FoundBeats?
// PlaybackController, TrackPlayer (slice 2). Main thread
fun positionNowMs(): Long                                        // asks the player, not the last update
fun heardNow(): Long?                                            // ticks; null: nothing is heard, or a changed sound is being prepared
// TracksController (slice 2, move: slice 6). Main thread
fun markBeat(touchedMsAgo: Long); fun removeMark(frame: Long); fun moveMark(frame: Long, to: Long)
// TrackTempo.kt (slice 2). Pure: the lines and the BPM that a track shows, whatever they come from
internal fun TracksState.linesOf(id: Int): BeatLines?
// SpeedMap.kt (slice 7). Pure. The one place that knows where a frame of the edited sound of a track is heard
internal class SpeedMap(track: Track) { fun heard(frame: Long): Long; fun frame(heard: Long): Long; val nodes: LongArray }
```

### Rules

**`beatsOfMarks`**

- **Marks less than 0.15 s after the last one kept are left out**: a cut can bring two together. So `grid.beats` can be shorter than the marks given.
- **Lines of a grid that is not steady** follow its beats, and go on evenly before the first and after the last.
- **A found beat:** the counts are the nearest ones of `found`. Marks 8 beats apart or more give the spacing by least squares; otherwise the spacing found, moved by the mean of the marks.
- **None:** the two nearest marks are one beat apart. With two marks only, the whole number of beats that brings the period nearest to `likely`, in octaves. Then outwards, one gap at a time: `q`, `S` = the period and the sum of squared counts from their mean, of the last 6 marks counted, or of all if these span under 8 beats; `x = gap / q`, count `D = round(x)`. **Sure** if `|x - D| + sqrt((2 * 0.0173 * D / (q sqrt(S)))² + (0.01 D)²) < 0.5`.
- `next` = after the last mark, twice as many beats as are counted, 16 at most; if that is past the end, before the first mark in the same way.

**Match with marks**

- A track with marks gives `match` the one grid of `beatsOfMarks`, also as the reference. One mark on a found beat: the found grid, moved. The tempo is always from 70.7 to 141.4%, as half and double go together.
- One mark and no found beat (slice 5): only the start moves, so that the mark is on the nearest line of the reference, whose lines go on at their spacing past both ends, as for `match`; the nearest of those that keep the start at 0:00 or later. Before that slice, nothing is changed: "Mark one more beat."

**The splices** (slice 7). `ideal(n)` is the broken line. The *deadline* is the first frame where the error leaves ±12.5 ms, and the sign of the jump is that of the piece there. Places are tried only since the speed last crossed 100%. If the speed changes before the next splice is possible, the jump is bounded by the largest and the smallest error up to there: without this rule the error reached 21 ms. The fade is that of the steepest piece. Errors are worked out in whole numbers, piece by piece, so that one piece gives today's samples: two nodes are one piece at exactly the tempo that has their length (the nearest, under 15,000 frames, where several do).

**Even out** (slice 7). With `m` the marks in time at 100% and their line `a + p c`: from one mark to the next the sound gets the length `p (c[i+1] - c[i])` instead of `m[i+1] - m[i]`, and keeps its own outside the marks. That ratio is kept for the stretch of the *recording* between the two (`evening`), so later cuts and copies change no speed. **Limit:** in a track with a repeated part, the time over a joint is not evened; *Save this sound* first, then **Even out**, does it. The start moves by `a + p c[0] - m[0]`, divided by the tempo, so that the first line stays. The tempo comes after, so AC22 needs no code. **As played** empties `evening`, and takes back that shift, which the first point carries: its `evened` minus its `frame` (010-11). Only differences of `evened` are heard. *Save this sound* writes it into the sound, and moves the marks to where they are heard.

**The file.** `marks=frame frame…` on one line, slice 3. `count=-3…3`, slice 8. `even=frame evened frame evened…`, version 6. `section=frame tempo`, version 7. Each is checked as an edit is: in order, inside the recording, speeds of 70 to 150%, 1000 at most. In `even=`, the frames are inside the recording and in order; `evened` need not be inside it, and can be under 0: only the speeds between two points are checked, and the values are kept as they are. `ProjectWork.Written` has them too, or a change is not "unsaved". `projects` cannot ask `SpeedMap` ([0021](0021-packages-of-shared.md)), so the length of an evened track is not checked on reading.

## Slices

A slice is a part of `docs/team/README.md`: one pull request into `main`. Lines are app code, **estimated**.

| | Slice | After it, the PO can | Needs | Lines | Acceptance criteria |
|---|---|---|---|---|---|
| **0** | `listen` | **Hear their own uneven take made even.** Files in the session, no pull request | One take from the PO | 0 | AC20 |
| **1** | `lines` | See the beats of every track as soon as **Tempo** opens, also while playing | | 450 | AC1 to AC5 |
| **2** | `marks` | **Mark beats by hand, also while listening, see the lines and the BPM, and Match a solo** | 1 | 850 | AC11, AC13 to AC16; AC12 without the drag |
| **3** | `keep-marks` | Find the marks again in a saved project, after *Save this sound* and after a crash | 2 | 150 | AC18 |
| **4** | `bpm` | Type a tempo in BPM, − and +, **Original tempo** | 2 | 350 | AC6, AC7, AC9, AC10 |
| **5** | `match-help` | Match with a single mark; be warned of a large change; be told what to mark, also in the reference | 2 | 250 | AC15 with one mark, AC17 |
| **6** | `move-marks` | Drag a mark. Do everything with the spoken actions | 4, 5 | 300 | AC12, AC19 |
| **7** | `even-out` | Make uneven playing steady, and take it back | 0 accepted, 3, 4 | 950 | AC21 to AC25 |
| **8** | `count` | **Count double**, **Count half** | 3, 4 | 150 | AC8 |
| **9** | `sections` | Split a track where its tempo changes | 7 | 950 | AC26 to AC29, AC31 |
| **10** | `split-advice` | Be told where to split | 9 | 120 | AC30 |

About 4,500 lines. **1 and 2 are the shortest path to the biggest value: 1,300 lines.** 7 and 9 are above the ideal of 800: their engine without its screens, or the reverse, would show nothing.

**No half screen on the way:**

- **Slice 2 removes the drag that stretched and the slider.** One finger then scrolls. Row 1 becomes **Mark a beat**, **Match**, **Done**; row 2 **−**, the percentage, **+**, "to guitar". − + and typing the percentage still slow down any track.
- **Until slice 3, marks last as long as the window**, as the lines of a **Match** do today, and *Save this sound* removes those of its track. The tempo and the place that they gave are saved. Slice 3 comes right after.
- **Slice 4 replaces the percentage by the BPM on every track at once**, and brings **⋮**, with **Original tempo** only. Slices 7 to 9 add their lines to it.
- Until slice 6, a mark is moved by removing it and adding it again.

### Tasks

Paths: `tracks/`, `projects/`, `ui/` are in `shared/src/main/kotlin/com/muffledduck/app/`.

| Task | What | Files | Needs |
|---|---|---|---|
| **1.1** | The search goes on while playing; the beats of each track as its rises arrive, and again when Undo changes its edits; one track alone | `tracks/BeatSearch`, `MatchTool`, `TracksController` (`prepare`) | |
| **1.2** | Lines in the lanes, "no clear beat", progress in the second line | `ui/tracks/BeatLines`, `TrackLanes`, `TracksScreen`, `ui/Phrases` | 1.1 |
| **2.1** | `Marks.hpp`, through JNI to `BeatEngine.marked` | `beat/`, `bridge/jni/BeatJni.cpp`, `tracks/BeatEngine`, `NativeBeatEngine`, its fake | |
| **2.2** | Marks in the track: add, remove, Undo, position at the touch, lines and BPM; Match takes their grid | `tracks/Track`, `TracksController`, new `MarkTool` and `TrackTempo`, `MatchTool`, `TrackPlayer`, `record/PlaybackController` | 1, 2.1 |
| **2.3** | The button, the drawing, the scroll, the place of the next mark (text, and a pale band two beats wide), "No clear beat in *name*. Mark two beats."; `TempoDrag` and the slider go | `ui/tracks/TempoPanel`, `TrackWaveform`, `BeatLines`, `TrackLanes`, `TracksScreen`, `MatchRow`, `ui/Phrases`, new `ui/TempoPhrases` | 2.2 |
| **3.1** | Marks in the project, the safety copy, and after *Save this sound* | `projects/ProjectText`, `ProjectDocument`, `tracks/ProjectWork`, `ProjectFiles`, `ProjectSession` | |
| **4.1** | A tempo set in BPM; **Original tempo** | `tracks/TempoTool`, `TracksController` | |
| **4.2** | The number, its dialog, **⋮** | `ui/tracks/TempoPanel`, `TrackDialogs`, `TracksScreen`, new `TempoMenu`, `ui/Phrases` | 4.1 |
| **5.1** | One mark; which reference is chosen in advance; what is said | `tracks/MatchTool`, `ui/tracks/MatchRow`, `ui/TempoPhrases` | |
| **6.1** | Drag a mark, dotted line, four spoken actions | `ui/tracks/TrackWaveform`, new `MarkDrag`, `TracksScreen`, `tracks/MarkTool`, `TracksController`, `ui/TempoPhrases` | |
| **7.1** | The broken line in the engine | `tempo/`, `bridge/MixWriter`, `SplicePlanner`, `TrackJni.cpp`, `tracks/TrackEngine`, `NativeTrackEngine`, `SplicePlans` | 0 |
| **7.2** | `SpeedMap`, `evening`, **Even out** and **As played**; the places that assume one tempo | `tracks/Track`, `Placing`, `Program`, `TrackPlayer`, `SpliceSearch`, `TracksState`, `TracksController`, new `SpeedMap` and `EvenTool` | 7.1 |
| **7.3** | Version 6, *Save this sound* | `projects/ProjectText`, `ProjectDocument`, `tracks/ProjectWork`, `ProjectFiles`, `ProjectSession` | `SpeedMap` of 7.2 |
| **7.4** | The waveform at a varying tempo: each column asks `SpeedMap` for its frames. The two lines of the menu, "even" in the lane, what is said | `tracks/WaveformGeometry`, `ui/tracks/WaveShape`, `TrackWaveform`, `TrackLanes`, `BeatLines`, `TempoMenu`, `MatchRow`, `ui/TempoPhrases` | 7.2 |
| **8.1** | The count of a track, in its lines, its number and its file | `tracks/TrackTempo`, `Track`, `TempoTool`, `TracksController`, `projects/ProjectText`, `ProjectDocument`, `tracks/ProjectWork`, `ProjectFiles`, `ui/tracks/TempoMenu`, `ui/TempoPhrases` | |
| **9.1** | Sections as data, their tempos in `SpeedMap`, version 7 | `tracks/Track`, `SpeedMap`, `projects/`, `tracks/ProjectWork` | |
| **9.2** | **Match** from the first section to the last, in C++ | `beat/`, `BeatJni.cpp`, `tracks/BeatEngine`, `NativeBeatEngine`, `MatchTool` | 9.1 |
| **9.3** | Split, join, the section at the cursor, the flags | new `tracks/SectionTool`, `TracksController`, `ui/tracks/` | 9.1 |
| **10.1** | `whereToSplit`, and its sentence | `beat/`, `BeatJni.cpp`, `tracks/BeatEngine`, `NativeBeatEngine`, `MatchTool`, `ui/tracks/MatchRow`, `ui/TempoPhrases` | |

Slices 9 and 10 get an ADR of their own, short, before they start: only their place in the file and in `SpeedMap` is decided here. What 7 teaches may change the rest, and the PO may drop them.

### Order, for two developers

| Step | Developer A | Developer B | Starts from |
|---|---|---|---|
| Now | | **0**, by the session itself: no developer | |
| 1 | **1.1**, then **1.2** | **2.1**, on the branch of slice 2 | `main` for both |
| 2 | **2.2**, then **2.3** | **7.1**, on the branch of slice 7, if the PO accepted the sound; otherwise **3.1**, once 2.2 has fixed `Track.marks` | A: `main` with 1 |
| 3 | **4.1**, then **4.2** | **3.1**, then **5.1** | **Three pull requests side by side**, all from `main` with 2 |
| 4 | **6.1** | **7.1** if not done | `main` with 4 and 5 |
| 5 | **7.2**, then **7.4** | **7.3**, once 7.2 has `SpeedMap` | `main` with 6 |
| 6 | **8.1** | | `main` with 7 |
| 7 | **9.1**, then **9.3** | **9.2**, then **10.1** on its own branch | `main` with 8 |

- **3, 4 and 5 share no file:** new texts are in `Phrases` for 4 and in `TempoPhrases` for 5. Screen tests of 5 go in a file of their own. They can be merged in any order; 3 first is best.
- **Files that force an order:** `TracksController` (1.1, 2.2, 4.1, 6.1, 7.2, 8.1, 9.3), `TracksScreen` (1.2, 2.3, 4.2, 6.1), `MatchTool` (1.1, 2.2, 5.1, 9.2, 10.1), `BeatJni.cpp` with `BeatEngine` (2.1, 9.2, 10.1), `ProjectText` with `ProjectWork` (3.1, 7.3, 8.1, 9.1).
- The team rule is "one part after the other". Side by side in step 3 is an exception, and safe: each starts from what the PO has merged.
- **Longest chain:** 1, 2, 4, 6, 7, 8, 9, 10. To the biggest value: 1, 2. **7 does not need 6 or 8 to work**, only their files: it can come before them if the PO wants **Even out** sooner.

### What can wait, at little loss

| Drop or postpone | Saved | Loss |
|---|---|---|
| **10** | 120 | Little: right mostly for steady players. The marks beside their lines show the place |
| **9** | 950 | The largest saving. **Even out** already puts a track that changes tempo onto a steady one. Lost: a change of tempo without evening each side. Decide after using 7 |
| **8** | 150 | The number can read 60 for 120. **Match** does not care |
| **Note starts** | 120 | None measured, see [above](#2-what-is-heard-when-the-button-is-touched). Not in the slices |

## Tests

| Slice | What proves it | Limit |
|---|---|---|
| 1 | Lines of a moved, cut, copied and stretched track, frames of a false engine; the search goes on under a playback, stops for a take | 0.03 s with the library, once |
| 2 | `beatsOfMarks`: each row of the design's table; 100 players who waver by 2%, taps 0.03 s off, gaps up to 16 beats, fixed seeds: **no count that is sure is wrong**; AC16 | Exact marks: lines within 1 ms |
| | `match` with the grid of two marks: tempos up to 15% apart, half and double, a reference with marks | 0.02 s |
| | A mark added while playing: the program does not change, so nothing is prepared again | `==` |
| 3 | A file with marks read by the rules of version 5: the same tracks. Marks after a cut, a copy, *Save this sound* | `==`; one frame |
| 4 | 90 for 100 BPM gives 90%; limits; one use, one step | 0.1% |
| 5 | One mark moves the start alone, to the nearest line; 89 and 111% are told, 91 and 109% are not | One frame |
| 6 | A drag moves one mark; each spoken action | |
| 7 | **Library:** the error at every splice and node, speeds 3, 10, 40% off, 5 seeds of 6 s at 8 kHz | 13 ms of the recording |
| | Two nodes against one tempo; any order of reading; a plan cut and given back | `==` |
| | Clicks at the nodes; a steady note | 13 ms / speed, none lost; 3 cents |
| | **Kotlin:** frame to ticks to frame through `SpeedMap`; **As played** gives the program of before; **Match**, then every mark on its line | `==`; `==`; 0.02 s |
| 8 | Lines and number change, the program does not | `==` |

**CI.** The last two full pull request runs took 247 and 315 s. **The limit is already touched**, by `PC app (Windows)` (223 to 312 s in four runs), which builds and starts the app without tests. The slowest tests took 239 s ("tracks screens"), but for one run of the C++ tests, 271 s. So:

- the C++ tests above stay under 3 s for each library in debug, and the 1,000 random cases of this ADR are not repeated;
- at most 8 new screen tests a slice, or the slice moves some to another of the four machines; the tests of the drag and the slider go in slice 2;
- whole-app tests: four for the feature (mark and match, BPM, even out and open again, sections);
- **2, 7, 9 and 10 change the JNI: run the nightly checks once before their merge**, and for 2 the checks by hand with Bluetooth.

## Objections to the design

1. **"Now mark a late beat too" fails on a solo** ([figures](#3-lines-count-match-split)): right in 1 case of 4 after 70 beats. *Proposed*, in the main path, step 3, and as the text: **"Now mark a beat near *0:09*."**, a place that the app gives and that goes further each time. No cost: slice 2 as counted. AC19 ("under a minute") then holds for a steady player; one who wavers needs a mark about every 16 beats.
2. **The start of the nearest note, AC11.** *Proposed:* "exactly at what is heard when the button is touched, or at the cursor". Look again after the PO's first real solos.
3. **AC30** holds for a steady player only. *Proposed:* "With one change of 2% or more **between two parts played steadily**, …".
4. **"Marks outside 70 to 150%", in AC17 and in the texts, cannot happen in Match**: half and double go together, so the result is always from 70.7 to 141.4%. *Proposed:* remove both. "Large change…" stays.
5. **The slider and the drag go with the marks (slice 2), the BPM comes after** (slice 4). The design has the BPM first, with two kinds of controls until the marks come.
6. **A mark in a repeated part is one mark**, shown in each copy. *Proposed:* one sentence under *Marks*, and in AC21: "in a track without a repeated part". The time over a joint of two copies is not evened.
7. **AC21:** the first line stays, unless the track would then begin before 0:00: it begins at 0:00.

## Consequences

- One engine for one tempo, evened playing and sections. No new library or dependency.
- `TracksController` grows by about 150 lines: each tool stays a class of its own.
- **Replaces** in [0019](0019-automatic-tempo.md): "a playback stops the search", and the lines held by a drag. In [0018](0018-tempo-by-splices.md): one tempo for a track. The rest of both stays.
- **If the PO refuses the sound of slice 0:** 7, 9 and 10 stop. 1 to 6 and 8 do not depend on it.
- **Unknown:** the ear's verdict, real solos, real taps, the delay of Bluetooth, every time on a phone.
