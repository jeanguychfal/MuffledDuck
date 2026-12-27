# 0019: Beats are found by our own library from where the sound gets louder, and Match is a pure function that says "not sure"

- **Status:** Accepted by the PO on 2026-12-25
- **Date:** 2026-12-25
- **Feature:** 008-sound-tools, part 4
- **Design doc:** [Automatic tempo](../design/008-sound-tools.md#automatic-tempo)

[0016](0016-sound-tools.md) has the order of everything and the [task list](0016-sound-tools.md#tasks) (part 4: 23 to 28), [0018](0018-tempo-by-splices.md) the sound at another tempo.

## Context

- The PO decided on 2026-12-25: one tap adjusts the tracks, never without being asked, and the user can correct the result by hand.
- The result is an ordinary tempo and start: nothing new in the sound, the mix or the project file.
- **Silence is preferred to a wrong match.** The repository is public, and the APK is given to users.

**How the figures were found.** Container (x86-64, clang `-O2`, one thread), throwaway C++ (sound to beats) and Python (match).

| Sounds | Real or synthetic |
|---|---|
| **First set:** 200 tracks, 40 each of drums, strummed guitar, bass, band, solo; 9 drum styles, shuffles and triplets included; 60 to 180 BPM; 30 to 120 s; each hit up to 10 ms off | **Synthetic:** random patterns played by FluidSynth (FluidR3). The constants were chosen on this set |
| **Second set:** 125 more, 25 of each kind | Synthetic, same program. **Nothing was tuned on it.** The figures below are its own unless said |
| 40 piano pieces of the [ASAP dataset](https://raw.githubusercontent.com/fosfrancesco/asap-dataset/master/README.md), 90 s each, with their beats | **Played by people**, on a piano that records the keys; the sound is FluidSynth's. Classical, so free playing |
| 8 example recordings of [librosa](https://raw.githubusercontent.com/librosa/data/main/README.md): folk song, drums and bass, trumpet, orchestra, speech… | **Recordings**, but some may be made by a program. Their true beats are not known, and nobody listened |
| 81 without a beat: noise, held notes, silence, 2 to 7 clicks, 40 of clicks at random times, 30 of notes and chords at random times | Synthetic |

**No take of the PO, no phone, no room noise.**

## Options

| Option | License, from its own page | Verdict |
|---|---|---|
| **Our own**: rises of the sound, repetition, best path | About 500 lines (estimate); uses `dsp::Fft` | **Chosen** |
| [aubio](https://raw.githubusercontent.com/aubio/aubio/master/README.md) | GPL 3 or later | Rejected: the whole app would become GPL (0018), and worse below |
| [BTrack](https://raw.githubusercontent.com/adamstark/BTrack/master/README.md) | GPL 3 | Rejected: license. Not measured |
| [Essentia](https://raw.githubusercontent.com/MTG/essentia/master/README.md) | Affero GPL 3 | Rejected: license. Not measured |
| [madmom](https://raw.githubusercontent.com/CPJKU/madmom/main/README.rst) | Models: CC BY-NC-SA, **no commercial use**. Python | Rejected |
| [Beat This!](https://raw.githubusercontent.com/CPJKU/beat_this/main/README.md), a neural network | MIT, weights included: 8 or 78 MB. Python and PyTorch; Android not mentioned. Its page says that some of its training recordings are copyrighted, and leaves the judgment to the user | **The fallback**, if real takes defeat ours. Not measured. Needs an engine for networks in the APK |
| [librosa](https://raw.githubusercontent.com/librosa/librosa/main/LICENSE.md) | ISC, Python | Only to compare |

20 tracks of each kind, first set: how many have 9 beats in 10 on a true beat, or on every half or second one.

| | Drums | Guitar | Bass | Band | Solo |
|---|---|---|---|---|---|
| **Ours** | 20 | 20 | 18 | 20 | 6 |
| aubio 0.4.9 | 14 | 13 | 12 | 14 | 3 |
| librosa | 20 | 2 | 4 | 13 | 0 |

Ours was tuned on these sounds and the others were not, so the gap says less than it seems.

## Measured

400 pairs for each row, tempos up to 15% apart, **the first beats within a fifth of a beat of each other before Match**, 5 s of silence before the first beat of the track. *Right*: from the first to the last beat.

| Second set | Right within 0.02 s | 0.02 to 0.04 s | **Wrong while sure** | "No clear beat" |
|---|---|---|---|---|
| Drums with drums | 100% | 0 | **0** | 0 |
| Guitar with guitar | 94% | 5% | **1%** | 0 |
| Drums and guitar, mixed | 85% | 14% | **1%** | 0 |
| A band, with drums, guitar or a band | 95% | 4% | **under 1%** | 0 |
| A bass, with drums, guitar or a band | 47% | 29% | **19%** | 5% |
| Drums, guitar and bass, mixed: AC39 | 67% | 21% | **10%** | 2% |
| A solo, with any of them | 4% | 1% | **under 1%** | 94% |

- First set: right within 0.04 s in 99.6% of drums and guitar, 92% of the AC39 mix (6% wrong), 87% of the basses (9% wrong). The two sets show how much it depends on the patterns.
- **What "wrong" is:** the tempo is right (within 0.1%) but **the place is half a beat or a beat off**. No tempo was wrong in the 2000 pairs of this set, one in those of the first.
- **0.02 to 0.04 s is mostly the instrument**: a strum lasts up to 60 ms, and several of these basses take 15 to 25 ms to sound after the note starts.
- **Tempo:** 0.006% off in the middle case, 0.03% for 95% of the pairs (0.05% between guitars). Over 2 minutes: 4 and 18 ms at the ends, as the match is made in the middle. **A line through all the beats is enough.**

**What stays in place, measured again.** The first version of this ADR kept the *start* of the track, and its pairs were placed so that this was right: the case of a silence was missing. The designer saw it. Share of matches placed wrongly, drums and guitar, then with bass:

| The user put the first beats together, and the track | Start kept (first version) | **First beat heard with the reference kept** |
|---|---|---|
| begins with 0.05 to 1.5 s of silence | 5%, 14% | **1%, 10%** |
| begins with 5 s of silence | **76%, 79%** | **1%, 10%** |
| enters 16 beats after the reference | 5%, 16% | 1%, 11% |
| began 16 beats before it | 84%, 86% | 1%, 10% |
| has 5 s of silence, and is at 104% already | 74%, 75% | 1%, 10% |
| has 10 s of real silence in its file (125 tracks less bands and solos) | Not measured | 1%, 10% |

| Other sounds | Result |
|---|---|
| 81 without a beat | "No clear beat" for all |
| 40 classical pieces played by people | Sure of 7: right for 5, **wrong for 2** (three beats counted for two, and a third of the beat) |
| 8 recordings | Sure of 5 |
| 4 of these 5 against their own copy slowed or sped up by 0018 to 95, 97, 105, 112% | Found again in 16 cases of 16: tempo within 0.008%, place within 5 ms. The fifth, a piece for celesta and strings: "not sure" 3 times, and **once wrong, by 0.6% and 0.14 s**. Two of the unsure ones: "not sure" 8 times of 8. This proves the match, not that the beats are those a person would tap |
| A track that speeds up by 4% over 30 s; 60 s; 120 s | "On average", 0.10 to 0.13 s; 0.24 to 0.28 s; "No clear beat" (12 tracks each; one is always "not sure"). Where they can be compared, the largest true distance is within 0.06 s of it, but for one track of 30 s: 0.09 |
| One bar repeated 4 times | Right for 28 drums, 29 guitars, 20 basses, of 30 each. **The others are wrong, not "not sure"** |
| Placed up to 0.45 beat away instead of 0.2 | Drums and guitar: right in 85%, the rest half a beat or a beat off |

| Time | 2 minutes | 31 minutes | 8 tracks of 2 minutes |
|---|---|---|---|
| Container: rises, then beats | 0.16 to 0.26 s, then 0.05 to 0.08 | 2.7 to 3.7 s, then 0.9 to 1.4 | 1.7 to 2.7 s (8 times one) |
| Phone, **assumed** 10 times slower | 2 to 3.5 s | 35 to 50 s | 17 to 27 s |

So the target of 5 s for one track holds by that assumption, and 10 s for two.

## Decision

```
beat/  (new library, depends on core and dsp)  sound -> rises -> beats; beats of two tracks -> tempo and start. No file, thread or UI
recording ─► Rises (once for each file, kept) ─► through the edits ─► findBeats ─► match(reference, track) ─► tempo, start
             slow, by steps, abandoned at will          fast                              pure
```

### Rises (`Rises`)

200 values a second. `N` = the smallest power of two of 0.021 s or more. Around each value, Hann window of `N`, `|FFT|²` (dsp::Fft, two values for one FFT), summed in 24 bands from 40 Hz to `min(11 kHz, 0.45 rate)`, equally spaced in log, each of one bin or more. `l = ln(1 + E / (0.01 * mean E of all bands and values + 1e-9))`. Value `t` = the sum over the bands `b` of `max(0, l[t][b] - max(l[t-3][b-1], l[t-3][b], l[t-3][b+1]))`. The neighbours silence a vibrato and the beating of a held chord.
The mean needs the whole sound, so the energies stay in memory during the search: 2 MB for 2 minutes, 36 MB for 31.

### From the recording to the edited sound

**The recording is analysed once, and its rises are moved through `EditedTime.pieces`**, repeated for copies, 0 in a gap. So a cut, a copy or another tempo reads no file again, and **a bar of too few beats counts with its copies**. Volumes and fades are ignored: only rises matter. An autotune too: it moves no attack by more than 10 ms (0013).

### Beats (`findBeats`)

1. **Even out:** smooth by 1/4, 1/2, 1/4; less the mean of 1 s around, not under 0; divided by its own RMS over 8 s around plus 0.2 times that of the whole.
2. **Repetition:** autocorrelation up to 6.2 s, over windows of 20 s that overlap by half, less its mean from 0.2 s on, 1 at zero. For each period from 0.25 to 1.5 s by steps of 0.4%: the mean of the largest value within 1.2% of 1, 2, 3 and 4 periods, with weights 1, 0.7, 0.35, 0.7, times `exp(-0.5 (log2(BPM / 115) / 0.85)²)`. That is the **strength**. The five best peaks, more than 5% apart, are the candidates.
3. **Best path** for each: `C[t] = g[t] / rms(g) + max(0, max over l of C[t - l] - 400 log2(l / period)²)`, `l` from 0.7 to 1.4 periods, `g` smoothed by a Gaussian of period / 32. Back from the best end.
4. **The time of a beat:** the largest value within 35 ms, then the moment before it, 50 ms at most, where the rise passes a quarter of it. So a strum counts from its first string.
5. **Clear beats:** a height of 0.7 or more after step 1, and of 4 or more before it. A candidate counts with 8 of them or more, and on half of its beats or more between the first and the last.
6. **Its line:** time = first + period * count, by weighted least squares, begun with 17 beats in the middle and widened. If 85% of the beats are within 0.04 s of it, the count of each is that of the line, which heals a beat lost in a pause; otherwise the count of the path, which follows a player who speeds up.
7. **No clear beat:** no candidate counts, or the best strength is under **0.16**.

### Match (`match`)

1. For each candidate of both tracks: `tempo` = period of the track / period of the reference, times the power of 2 that brings it nearest to 1. So it is always between 70.7 and 141.4%, inside the limits of a tempo: 150% is counted as 75%. Its score: both strengths, each divided by the best of its track, times `exp(-0.5 (log2(tempo) / 0.2)²)`. The best wins. **If another tempo, more than 1% away, has over 0.85 of its score: not sure.** Comparing pairs rather than each track alone rejects three beats taken for two.
2. **What the user placed is kept.** The *anchor* is the first clear beat of the track that is heard now between the first and last beat of the reference, one step of margin included; the first beat of the track if there is none. With the new tempo, the start is first moved so that the anchor stays at the time where it is heard now. Everything below is judged from there, never from the start of the track.
3. **The step of the place** is the shorter of the two periods as heard, halved while it is over 0.6 s. **Only if that halved nothing**, and the step is over 0.3 s, it is halved once if a track is over 0.8 times as strong between its beats as on them (`between`). The mean of the 17 beats from the anchor on goes to the nearest step: half a step at most, so 0.3 s. **AC40:** for a steady track, the anchor so moves by half a beat at most, to within 0.05 s, as one beat can be off the mean of the 17. For one that drifts, by up to `apart` more (0.3 s at most), as step 4 fits all the beats and not the first ones. The start itself can move by more.
4. **The fit, for a count `j0`** (the count of the reference at the first beat of the track; step 3 chose it). Beats are paired by their count. Outside its beats, the reference goes on **from its first and its last beat**, by its period: not along its line, which passes beside them if it drifts. Tempo and place by least squares, less weight to those far off. Tempo rounded to 0.01%, then the place kept right at `c`, the weighted mean time of the paired beats, in seconds of the track.
   **A track that has this tempo already keeps its step.** If the tempo found is within 0.1% of the one the track has, compare for each fit `away = |(start + c / tempo) - (start now + c / tempo now)|`. Try `j0` plus one step, and go on that way while `away` gets smaller; then the same with one step less. Keep the fit with the smallest `away`. The first 17 beats no longer count: in a track that drifts, they can be over half a step from the fit, and each **Match** would move it by a step more.
   If the start is before 0:00, one step is added to `j0` and the fit made again, until it is not.
5. **Not sure** if fewer than half of the pairs are within 0.1 s, or if, averaged over 9 beats, they part by more than 0.3 s. That largest distance is `apart`: over 0.05 s, "on average".
6. A result within 0.02% of the tempo, and 5 ms at the anchor, of what the track has changes nothing: a second **Match** adds no step. **A track that the user moved by a whole beat on purpose stays on that beat** too: by step 4, that place is the nearest. If the reference drifts, it is only fitted again there, by less than 0.1 s.
   Measured on random pairs, second and third **Match**, then moved by a beat: with a track that drifts by up to 4%, nothing changes in 20 000 pairs (534 moved by a step before this rule), and nothing in 19 000 where the reference drifts too (463 before). Moved by a beat on purpose: no track goes back with a steady reference; with one that drifts, 17 of 37 000 are moved by more than 0.1 s, or "not sure". No figure of the tables above changes. **Known limit**, from the review of task 23 with other random pairs: where the reference drifts too, a second **Match** moved 4 of about 38 500 pairs by a step; **Undo** gives the place back.

### In the app

- **`MatchTool`** beside `TempoTool`, which stays the one way to change a tempo by hand. **One tap, one step:** `ToolWindow.change` takes **a list of tracks** and their shapes (from task 05 on, see [below](#what-parts-1-to-3-prepare)), so all tempos and starts are one step of **Undo**.
- **Reference:** the user's choice, kept while the window is open; otherwise the first track of the list with a clear beat, other than the current one. After a **Match** it is kept.
- **Set by hand:** `TracksState.byHand: Set<Int>`, the tracks whose tempo the user was the last to change, 100% included. `TempoTool` adds, **Match** removes those it matched, opening a project fills it with every tempo that is not 100%. `Step` has it too, so **Undo** brings it back. Not in the project file, not part of *changes not saved*. *Save this sound* keeps it as it is.
- **Project file:** version 5 is enough, nothing is added. AC50 holds by construction.
- **`BeatSearch`** makes the rises on `workDispatcher`, as `NoteSearch`: one recording at a time, by steps of 5 s of sound, on a number that is checked between steps; kept for each file while the window is open (100 kB for 2 minutes, 1.5 MB for 31).
  - **It begins when Tempo opens**, the current track and the reference first, then the others: the tap then answers at once, or waits only for the rest. It shows nothing and changes nothing. A take, a playback, a preparation, a save or an export stops it, and it goes on afterwards. `SpliceSearch` waits for it. Cost: the seconds of the table, once for each recording, lost only if **Match** is never used.
  - On the tap: playback pauses, "Finding the beats… 40%", the rest disabled. **Done**, back and a take give it up: nothing has changed. The step is added once all tracks are known.
- **The lines and the BPM are those that the match used**, not those of the strongest candidate of each track: they differ, or count 60 for 120, in 4 matches of 10. So each matched track has its own pair of line sets, its own and that of the reference, and choosing a track shows its pair. A track that is not matched, and the reference when it is the current track, show their strongest candidate.
  - **The lines of a candidate:** if its beats are steady, its line, `first + period * count`, for every count from the first beat to the last, lost beats included. Otherwise the beats, and between them where one is lost. A period over 1.2 s gets a line halfway too, and twice the BPM.
  - **BPM, in one count:** the reference as above; the track, its own times `2^k`, the power of 2 of step 1. At another tempo, times the tempo. "As *guitar*" when they are within 0.1.
  - Measured on 793 matches, bass included: the lines of the slower set are within 0.05 s of a line of the other, or of halfway between two, **in all**; half of the matches within 0.003 s at their worst line. BPM within 0.1 in all, 0.05 in 99%.
  - They are kept as frames of the recording and drawn through `pieces` and `ticksAt`: they follow cuts, copies and tempo without a wait. In a copy, only the lines of the part it repeats. **Match** works them out again if the edits changed.
  - Only those in view are drawn, found by bisection, one in 2, 4, 8… so that they are 8 dp apart or more: about 45 at most at 360 dp, for thousands of beats.
  - **Holding a line:** `TempoDrag` has a list of places that can be held, and one of places to stick to. In part 3 both are empty. With lines 32 dp apart or more: held within 16 dp, sticks within 8 dp.
  - **In the list:** `Placing.snapped` gets more points: the starts at which a line of the track is on one of the reference, only while **Tempo** is open and lines are 16 dp apart or more. Decided by the PM on 2026-12-27: they come after 0, the cursor and the starts and ends of the other tracks, and only if the two sets of lines have the same BPM as heard within 0.1, or half or double. A drag back to where it started moves nothing.
  - Decided with it: a line is held only if it is 16 dp or more after the start of the track; where lines are thinned, those of the track are the nearest to the drawn ones of the reference, so that a cut or a copy does not make matched lines look unmatched; each line has an edge in the colour of the background.
- **AC37**, the dotted line, is in part 3, **task 18**: `TempoDrag` gives the time it holds, `TracksScreen` keeps it, `TrackWaveform` and `TrackLanes` draw it. Part 4 only changes what is held.
- **Failure:** a file that cannot be read, one log line without its name: the track is left out, with "*name* can no longer be read".

## API

```cpp
// beat/include/muffledduck/beat/Rises.hpp. Library md_beat, alias muffledduck::beat, links core and dsp. Not real-time
namespace muffledduck::beat {
inline constexpr int kRisesPerSecond = 200;
class Rises {
public:
    /// Throws std::invalid_argument: a rate outside 8000 to 192000. `sound` outlives this. One thread at a time.
    Rises(core::ISampleSource& sound, std::uint32_t sampleRate);
    [[nodiscard]] bool step();                                        ///< 5 s of sound. True: done. Throws what the sound throws.
    [[nodiscard]] int permille() const noexcept;                      ///< Never goes back.
    [[nodiscard]] const std::vector<float>& values() const noexcept;  ///< After true.
};

// beat/Beats.hpp. Pure. Seconds of the sound of the rises
struct Beat { double time = 0; double count = 0; };
struct Grid { double first = 0; double period = 0; float strength = 0; float between = 0; bool steady = false; std::vector<Beat> beats; };  ///< between: strength halfway, 1 is as on the beats.
struct Beats { std::vector<Grid> grids; };                            ///< The strongest first. Empty: no clear beat.
[[nodiscard]] Beats findBeats(std::span<const float> rises);
[[nodiscard]] std::vector<double> linesOf(const Grid& grid);          ///< Every line to draw, lost beats and halves included.
[[nodiscard]] double linesPerMinute(const Grid& grid) noexcept;

// beat/Match.hpp. Pure
struct Placed { const Beats& beats; std::uint32_t tempo = 10000; double start = 0; };      ///< tempo: hundredths of a percent, as heard now. start: seconds.
struct Matched {
    std::uint32_t tempo = 10000; double start = 0; double apart = 0;
    std::size_t referenceGrid = 0; std::size_t trackGrid = 0;         ///< Those used, in Beats::grids.
    double count = 1;                                                 ///< Beats of the reference for one of the track: a power of 2.
};
[[nodiscard]] std::optional<Matched> match(const Placed& reference, const Placed& track);   ///< Empty: not sure. The tempo is between 7071 and 14142.
}

// bridge/RisesFinder.hpp: a file to rises, by steps. The same contract as PitchFinder (0014), worker thread
```

```kotlin
// BeatEngine.kt, NativeBeatEngine.kt. Worker thread. Null: failed, logged
interface BeatEngine {
    fun open(file: File, sampleRate: Int, recordedFrames: Long): RisesSearch?
    fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>): FoundBeats?        // through the edits
    fun match(reference: PlacedBeats, track: PlacedBeats): BeatMatch?                       // null: not sure
}
interface RisesSearch { fun step(): Int?; fun result(): FloatArray; fun close() }           // step: per mille
class BeatLines(val frames: LongArray, val bpm: Float)                                       // frames of the recording; bpm at 100%, in the count of the reference
class FoundBeats(val grids: DoubleArray, val strongest: BeatLines)                          // grids: for `match` only
class PlacedBeats(val beats: FoundBeats, val tempo: Int, val startSeconds: Double)
data class BeatMatch(val tempo: Int, val startSeconds: Double, val apart: Float, val reference: BeatLines, val track: BeatLines)   // the lines used

// MatchTool.kt. Main thread. The rules, without sound: which track is the reference, which ones change, what is said
data class MatchState(val reference: Int?, val chosen: Boolean, val percent: Int?, val found: Map<Int, FoundBeats>, val matched: Map<Int, BeatMatch>, val said: MatchSaid?)
internal class MatchTool(window: ToolWindow, search: BeatSearch) { fun opened(); fun setReference(id: Int); fun match(); fun giveUp(); fun close() }
// TracksController: match(), setReference(id). TracksState: match: MatchState?, byHand: Set<Int>. Step: byHand: Set<Int>
```

## Tests

| Where | What |
|---|---|
| **`md_tests_beat`** | Rises: a click at its time within 5 ms, 8 to 192 kHz; blocks `==`; silence is 0. `findBeats`: 60 to 180 BPM, period within 0.03%; each noise, held note and random case of AC43: empty, 100 random seeds; 7 beats: empty, 8: found |
| | `match`: beats made without sound: 0.01% and 2 ms when exact; 60 against 120 gives 100%, the same BPM, and lines that agree; **10 s of silence before the first beat, a track that enters late or began before, one at 104% already: the anchor stays** (AC40); a match that uses the second candidate gives its lines; before 0:00; two answers too close; periods of 0.75 and 0.5 s, a ratio of 150%, give 75%; the drift of AC44; **a match done two and three times changes nothing, also for a track that drifts:** 150 beats that speed up by 4% over 60 s, `steady = false`, first at 0.3 s, average period 0.400105; the reference 190 beats at `0.3 + 0.400105 k`, start 2.0; the track at 1.80 s, 100%. Moved by one beat afterwards, it stays there. Second and third match also on 1000 random pairs that drift by up to 4%, the reference too |
| | **AC39** on 100 pairs of synthetic drums, strums and bass, fixed seeds, 30 s, made in the test by `dsp::SignalGenerator` and noise, with sharp attacks |
| **`md_tests_bridge`** | `RisesFinder` as `PitchFinder`; a changed, missing or damaged file |
| **`PT/tracks/`** | AC38, AC40 to AC42, AC45 to AC48 with a false engine; `byHand` through every command, **Undo**, save and opening; AC46 as a list of every public command of the controller; given up at each moment |
| **Real library** | AC38 and AC50 with sound; a bar repeated 4 times |
| **`PT/ui/`, screenshots** | AC49, AC51 |

## The trial, together with that of task 14

**One round for the PO.** Task 23 is built with 14, before part 3. The PO gives the takes once and gets both answers.

1. **The PO gives** the three takes of [0018](0018-tempo-by-splices.md#the-po-listens-task-14-before-any-tempo-screen), **1 to 2 minutes each**, one of them a solo if possible, and **two takes of one song** at slightly different speeds. For the pair, the PO says roughly when both start together.
2. **The session runs** `muffledduck match REFERENCE.wav TRACK.wav FOLDER [--start SECONDS]`, or with one file for its beats alone. It writes:

| File | What the PO listens for |
|---|---|
| `guitar beats.wav` | The take, with a soft tick on each beat found. **Are the ticks where you would tap your foot?** |
| `guitar + sax before.wav`, `… matched.wav` | Both together, as played and after **Match**. Do they stay together to the end? |

   It prints, for each take: BPM, strength, beats, and "clear" or "no clear beat"; for a pair: tempo, start, largest distance. The session gives the PO these numbers as one table. Same rules for errors, sound level and existing files as `stretch`.
3. **The PO answers** for each take: *right*, *wrong*, *no beat found*.

- **The rule of 0018 on private takes holds:** no take, nor anything made from one, goes into git, a CI artifact or a CI log. The numbers of the table may be written here, without names.
- **Accepted:** the ticks are right on the drums and on the chords, the pair stays together, and no take is *wrong* while "clear". **Otherwise:** the three constants (0.16, 0.85, 0.5) are tried again on these takes, once. If that fails, the PO chooses: Beat This! (cost not known before a trial of its own, about one task), or part 4 without it. **Parts 1 to 3 do not depend on the answer.**
- Five takes can show that it fails, not how often it works. AC52 looks again on the phone.

## Answers to the designer

| # | Answer |
|---|---|
| 1 | Our own; the tables above. **AC43 can be met. AC39 cannot, as written**: objection 2 |
| 2 | Yes. 0.006%, 0.03% at worst for 95% |
| 3 | The recording, once. Copies count: the rises are repeated with them |
| 4 | `match`, in C++, so that the trial and the app run the same code. `change` takes a list |
| 5 | `byHand`, in the state and in each step. Version 5 is enough |
| 6 | Bisection and thinning; two lists in `TempoDrag`; more points in `snapped` |
| 7 | Yes, it begins when **Tempo** opens. In the second line, "Finding the beats… 40%" is where "Finding the sounds…" is |
| 8 | Task 18 |
| 9 | Task 23, one round with task 14 |

**The two points of the last round:**

| Point | Answer |
|---|---|
| The first beat must stay, not the start | **The designer is right, and it was serious**: 3 matches in 4 went wrong with 5 s of silence. Corrected in [Match](#match-match), steps 2 to 4, and measured again: the figures of the design hold |
| Lines and BPM of the beats that the match used | **Right too**: 4 matches in 10. `BeatMatch` now has both line sets and one count of BPM |

## Objections to the design

**Settled:** all accepted by the designer, but for the 16 beats of 5, refused with reason: the bar measured has 16. Kept here for the reasons.

1. **The example is the worst case.** The main path matches a **sax** to a guitar in one tap. A solo gives "No clear beat" in more than 9 cases of 10. It is almost never wrong, but the one tap then does nothing. The design says so further down, but the PO will approve from the main path. *Proposed:* a second guitar, or drums, in steps 9 and 10 and in the drawing; and one sentence there: "With a solo, expect to do it by hand." No cost. *To do better for a solo:* judge it by the beats of the reference, 1 or 2 tasks, result unknown.
2. **AC39.** *Proposed:* "For pairs of drums and strummed guitar, at least 9 in 10 have their beats within **0.04** second, and at most 1 in 20 is wrong. With a bass, at least 3 in 4, and at most **1 in 5** is wrong, by half a beat or a beat." Measured on the second set: 99% and 1%; with a bass 76% and 19%. 0.02 second is less than a strum lasts. Its test makes sharp attacks, where 0.02 can be kept for drums. *Cheaper than a better finder:* the lines show the error, and one drag in the list corrects it.
3. **"About in place" must have a number.** The place is right if the track is within about **a fifth of a beat** (0.1 s at 120 BPM). Placed anywhere up to nearly half a beat away, 1 match in 7 of drums and guitar, and 1 in 3 with a bass, is half a beat or a beat off. *Proposed:* say it in *What is set*: "within a tenth of a second". No cost. The step is often half a beat, so AC40 holds.
4. **AC44.** *Proposed:* "speeds up evenly by 4% **over 30 to 60 seconds**… right within **0.06** second". Over 2 minutes the beats part by half a second, and the app says "No clear beat", as it should.
5. **One bar of bass, repeated**, is wrong in 1 case of 3, and sure. *Proposed:* one line under *What to expect*. *Or:* 16 beats instead of 8 for a track with copies: no cost, more "No clear beat". Not measured.
6. **Match changes tracks out of sight.** With 1 match in 10 placed wrongly in mixes with a bass, a project of 8 tracks will often have one moved wrongly that nobody looks at. *Proposed:* keep it, as **Undo** takes all back, but let the second line name the tracks matched when there are three or fewer: "guitar 2, bass matched." No cost. *Cheaper and safer:* only the current track, choice 12 of the design: half a task less.

## What parts 1 to 3 prepare

Small now, dear later. In the tasks of [0016](0016-sound-tools.md#tasks):

| Task | Change |
|---|---|
| 05 | `ToolWindow.change` takes a list of tracks. Repeat gives one |
| 17 | `TempoTool.set` says who sets it, and is the only way |
| 18 | The dotted line of AC37; `TempoDrag` with its two empty lists; the slider's row can hold one more control |
| 14 | `muffledduck match` uses its writing of files: shared in `apps/cli/`, not copied |

Nothing else changes: the order of the sound, the file and the splices stay.

## Consequences

- One new library, `beat`, about the size of `tempo`. No dependency.
- **Unknown:** real takes, room noise, every time on a phone, and whether the beats found are those the PO feels.
- The app will be wrong while sure at times. The lines, the percentage and **Undo** are part of the solution, not decoration.
