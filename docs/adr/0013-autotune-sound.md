# 0013: Autotune finds the notes once, then moves single periods of the recording while it is read

- **Status:** Accepted by the PM, PO review at delivery
- **Date:** 2026-12-24
- **Feature:** 007-autotune
- **Design doc:** [007-autotune](../design/007-autotune.md)

The C++ side: finding the notes, moving them, the bridge. [ADR 0014](0014-autotune-in-the-app.md) has the data, the rules of key and strength, the screens, **the objections to the design and the task list**.

## Context

- One range for a voice, a tenor sax and a guitar, D2 to E6, without a question to the user. The same notes serve the automatic part and the correction by hand.
- `MixWriter` reads each track by range, in any order, through `core::ISampleSource`. Edits are layers over the file ([0008](0008-edit-library.md)); nothing stays open ([0012](0012-tracks-as-data.md)).
- `dsp::YinPitchDetector` finds one period in one window. Nothing in the project changes a pitch.

**How the figures below were found.** A throwaway prototype of this design, outside the repository, clang 18 `-O2`, one thread, in the container (x86-64). The sounds are made by a program: a voice (pulses through 4 formants,
with jitter and breath), a sax (partials, breath), a plucked string (decaying, slightly inharmonic, with a click). **There was no real recording and no phone.** See [what is not proven](#what-is-not-proven).

## Options

**Moving the pitch**

| Option | Measured or known | Verdict |
|---|---|---|
| **TD-PSOLA**: copy the recording period by period, closer together or further apart | In tune within 0.5 cent on a held note moved by 2 to 5 semitones. Formants within 2.0% for a move of 2 semitones, all together. Attacks within 1.8 ms. 2 minutes in 25 to 37 ms | **Chosen.** Any range can be computed alone, always with the same samples |
| Phase vocoder with a spectral envelope (own prototype, window 2048, hop 512) | Formants as good. **Attacks moved by 11 to 24 ms, against the 10 of AC7**, and heard before they start, at -26 to -41 dB. 101 s in 2.0 s | Rejected. Each frame also depends on all the frames before, so a range cannot be read alone |
| [WORLD](https://github.com/mmorise/World), modified BSD | Not measured. It makes the whole sound again from a model of a voice | Rejected: also changes what is in tune, and is made for speech, not for a sax or a guitar |
| [Signalsmith Stretch](https://github.com/Signalsmith-Audio/signalsmith-stretch), MIT | Not measured. Its own page says that its formant correction is less sharp than PSOLA's | Rejected: a stream that depends on where it starts, and a second dependency for its FFT |
| [Rubber Band](https://github.com/breakfastquay/rubberband), GPL or a paid license | Not measured | Rejected: license |

**The rest**

| Question | Chosen | Rejected |
|---|---|---|
| Where the corrected sound is kept | **Nowhere: computed when read.** It costs 25 to 50 ms for 2 minutes, less than writing the file | A temporary file per track: 17 MB for 2 minutes, to write again at each change, to delete, and to find again after an Undo |
| Where it is in the chain | **Directly over the file, below the edits.** AC11 is then true by construction | Over the edits: a cut would change what is found |
| What is kept | **The map of the notes**, plain numbers, owned by the app (0014) | A native object: a handle for each recording, removed ones included |
| Finding the pitch | **Our YIN on the sound at 16 to 32 kHz, then the best path through its candidates** | YIN's own choice, frame by frame: octave errors. Autocorrelation at the full rate: slower, same result |
| Cutting into notes | **The cut that costs least over a whole phrase** (dynamic programming) | A threshold on the distance from the note before: it cuts a wide vibrato |

## Decision

```
tune/      (new, depends on core and dsp) PitchAnalysis: sound -> PitchMap.  TunedSource: sound + PitchMap + moves -> sound. No file, no thread, no UI
bridge/    PitchFinder: opens the file, runs PitchAnalysis by steps, closes.  MixWriter: puts TunedSource between the file and its edits
           jni/PitchJni.cpp (new), jni/TrackJni.cpp

file ─► FiniteSound ─► [TunedSource] ─► editedSound ─► [ResampledSource] ─► MixSource ─► preview or export
```

Not real-time code: it allocates and blocks on the disk. `PitchFinder` runs on a worker thread, `MixWriter` on `audio-control`. Peaks still come from `readTrack`, from the recording without its correction: **a change of
autotune computes no waveform**.

### The map

- A **mark** is a place in the recording, a fraction of a frame, one for each period, always at the same point of the wave.
- A **note** is a run of marks with one pitch. Every mark is in exactly one note. A **phrase** is a run of notes that are `joined`. Between phrases there is no mark: the sound there is never touched.
- `pitches` has the pitch at each mark. Pitches are MIDI numbers with fractions, for A4 = 440 Hz: `69 + 12 log2(f / 440)`.

### Finding the notes

`fs` is the rate of the file. All steps are deterministic. Constants are in `tune/src/`, as `constexpr`.

**1. Frames, every 10 ms** (`PitchPath`): `H = round(0.01 fs / D)` samples of the reduced sound. The frame `k` is at `k H D` in the recording, everywhere: not at `0.01 k fs`.

- `D = max(1, fs / 16000)`, integer division. If `D > 1`, a low-pass and one sample kept out of `D`: `16 D + 1` points, `sinc(0.9 i / D)` × `0.5 + 0.5 cos(pi i / (8D + 1))`, `i` from `-8D` to `8D`, divided by their sum. Silence outside the sound. Add the products in 8 separate sums (0011).
- `YinPitchDetector` at `fs / D`: 69 to `min(1400, fs / D / 3)` Hz, `silenceRms` 0.0005, window the smallest power of two whose half is greater than `ceil(fs / D / 69) + 2`. Window centered on the frame. Only its `rms` and `normalizedDifference()` are used; below `silenceRms` the frame has no candidate, and the difference must not be read.
- **Candidates:** each lag from `minLag` to `maxLag` where the difference `c` is a local minimum (`c[t] <= c[t-1]`, `c[t] < c[t+1]`) under 0.45. Parabola through the three points for the lag and the value. `cost = 2/3 * sqrt(max(0, value)) + 0.04 log2(1400 * period)`, `period` in seconds. Keep the 4 lowest costs.
- Also keep, for each frame, `lowest`: the smallest `c[t]` from `minLag` to `maxLag`, as read, without the parabola. Without a candidate because of `silenceRms`: infinity.

**2. Path.** States of a frame: its candidates, and "no note", which costs 0.45. From one candidate to the next: `|log2(lag / lag before)|`. Into or out of "no note": 0.15. Before the first frame: "no note". Keep the cheapest path (Viterbi).

- The 0.04 for each octave is what prevents a period of two or three times the right one. **The square root prevents half the period.** When the 2nd harmonic sits on a formant, `value` is about 0.05 at half the period and 0.001 at the right one: a small difference, but a large ratio, and the root sees ratios.
  With `max(0, value) + 0.08 log2(…)`, as first written, the test voice was read an octave up from about 64.2 to 65.7. The 2/3 keeps the cost of a candidate at the limit of 0.45 equal to that of "no note".
  Measured at 44.1 kHz: this voice and 5 vowels, first formant × 0.85, 0.925, 1, 1.075, 1.15, from 38 to 82 by quarter tones: 5310 notes, an error of an octave in 95 with the first cost, **in 1 with this one**. With the 0.08 only lowered to 0.04: 31, to 0.02: 13.
- **Short gaps are filled**, after the best path, from left to right. For 1 to 6 frames of "no note" between two frames with a period `p0` (before) and `p1` (after), if `lowest < 0.7` in **every** one of them and `max(p0, p1) <= 2.5 * min(p0, p1)`: the `i`-th of the `n` gets the period `p0 * (p1 / p0)^(i / (n + 1))`. Nothing else changes.
  A fast slide between two joined notes gives no candidate for 10 to 50 ms, as the window holds both. Without this rule the phrase ended there: the slide was left as played between two corrected notes, and the second was not `joined`.
  For 424 joined steps of 1 to 7 semitones, D2 to B♭5, voice and sax: 173 were split with slides of 30 ms and 98 with 60 ms; with the rule, 6 and 3. Joined octaves, 72 for each slide: 17 and 4 are split, against 72 and 66. An "s", an "h" or a silence of 40 to 60 ms still ends the phrase (1512 notes, no error). With 0.8, consonants are filled; with 0.6, more steps stay split.
  The 2.5 keeps the end of a note from being joined to the ringing of a formant, at a period up to 10 times shorter. Without it, 48 of 540 ends of notes had marks at a wrong distance; with it, none. A limit of 2 is no better there, and splits a few more octaves.

**3. Marks** (`PeriodMarks`), for each run of frames with a candidate, of 50 ms or more. **A run is ended after 10 s**, so that no step is long. The run goes from half a frame before its first frame to half a frame after its last.

- First mark: the largest `|x|` within half a period of the loudest frame. From there, one mark after the other, to the right and then to the left, until the run's end.
- Next mark: with `T` the period of the path at this place (linear between frames), compare the window of one period around the mark, `x[m - h, m + h)`, `h = round(T) / 2`, with the same window `t` frames further, for `t` from `round(T) - r - 1` to `round(T) + r + 1`,
  `r = max(2, round(0.08 T))`. Take the largest `sum(x y) / sqrt(sum(y y))` that is not at an end of that range, then a parabola, limited to half a frame. The new mark is at `m` plus that distance, not rounded; `m` is rounded only to read the sound.
- A run with fewer than 5 marks is dropped.
- `pitches[i]`: from the mean period between the first mark at least 10 ms before and the first at least 10 ms after, or the ends of the run.

**4. Attacks.** A plucked note must start where it started. `E[i]` is the mean of `(x[n] - x[n-1])²` over the period around mark `i`. With `b = max(E[i-2], E[i-3], E[i-4])`, there is an attack if `E[i] > 4 b`, at mark `i - 1` if
`E[i-1] > 1.5 b`, otherwise at `i`. It counts only if it is more than 50 ms after the phrase's start and before the run's end. **The phrase ends before that mark, the mark is removed, a new phrase starts after it**, and the search goes on 5 marks later. The attack itself is thus the recording, untouched.

**5. Notes** (`NoteSplitter`), in each phrase.

- Pitches read every 10 ms: that of the last mark at or before that time. Choose the cuts that make the smallest sum, over the pieces, of `sum((p - mean)²) + 6`, in semitones². Dynamic programming with running sums, pieces of 1000 values at most. The 6 is
  0.06 semitone² × seconds: about what a vibrato of ±100 cents would save if it were cut at each half turn.
- **Pitch of a note:** without 60 ms at both ends if it lasts more than 240 ms. The median, weighted by the length of each period, then the mean, weighted as well, of what is within 1.5 semitones of it.
- Then repeat until nothing changes: two neighbours whose pitches are less than 0.4 apart become one; otherwise a piece shorter than 60 ms joins the nearer of its neighbours in pitch.

**6. Is it clear?** `clearSeconds` is the sum of the notes, from their first to their last mark. `soundSeconds` counts the frames with an rms above `max(0.001, 0.03 L)`, where `L` is the 95th percentile of the rms values above 0.001. The app decides what to say (0014).

### Moving them

`TunedSource` receives one `NoteMove` for each note: by how many semitones, and how much of what is inside the note is flattened (0 to 1). It knows nothing of keys, strength or A4.

**The plan**, made once by the constructor (4 ms for 2 minutes), is a list of `Grain { double at; double shift; }`: "at this place, the recording is heard `shift` frames later".
For each phrase, with `a[j]` its marks, `c[j]` their pitches, and for the note of mark `j`: `move`, `flat`, `mid` its pitch:

```
if every move and flat of the phrase is 0: no grain. The recording passes as it is.
s[j] = move + flat * (mid - c[j])                                        semitones, for each mark
between two joined notes A and B, B starting at mark time t:
    half = min(0.030 * fs * (1 - (flatA + flatB) / 2), length of A / 3, length of B / 3)
    if half >= 1, for the marks within half of t:  w = 0.5 + 0.5 sin(pi/2 * (a[j] - t) / half);  s[j] = (1 - w) * sA[j] + w * sB[j]
                                                                         sA, sB: the formula of s with the move, flat and mid of A, of B
at = a[0]; j = 0; add {at, 0}
loop:
    own    = a[j+1] - a[j]            (for the last mark: a[j] - a[j-1])
    smooth = fs / (440 * 2^((c[j] - 69) / 12))
    P      = ((1 - flat[j]) * own + flat[j] * smooth) * 2^(-s[j] / 12)
    at += P;  if at > a[last] - P / 2: stop
    while a[j+1] is at least as near to at as a[j]: j++
    add {at, at - a[j]}               (0 if smaller than 1e-6)
add {a[last], 0}, marked as the last of the phrase
```

**Reading** `[first, first + n)`: read the recording there, with a margin of `3 × M + 32` frames on both sides, `M` the longest `own` or `P` of the plan, and copy it. Then, for each two neighbouring grains `l`, `r` of a phrase that touch the range, unless both shifts are 0:

```
u = clamp(((n - l.at) / (r.at - l.at) - 0.3) / 0.7, 0, 1);  g = 0.5 + 0.5 cos(pi u)
out[n] = g * x(n - l.shift) + (1 - g) * x(n - r.shift)          for ceil(l.at) <= n < ceil(r.at)
```

- `x` at a fraction of a frame: 16 points of `sinc` × Kaiser (beta 7), in a table of 256 fractions, each divided by its sum. Same Bessel series as `ResampledSource`: libc++ has no `std::cyl_bessel_i`.
- **Always compute the whole stretch from `l` to `r`, then keep what is asked for.** `g` may be computed by recurrence, but always from the start of the stretch. This is what makes the samples independent of the blocks.
- The 0.3 keeps each pulse and what follows it whole. From 0 instead, the voice loses 0.7 dB more, and the first two formants are more than 5% off in 10 cases of 70, not 5. From 0.7, all the formants together are up to 7.8% off. Between 0.1 and 0.3, and with the marks up to a tenth of a period later, nothing is clearly better on five vowels, and the worst case of the first two stays at 6.8 to 7.0% for the test voice.

### Why the criteria are exact

| Criterion | Reason |
|---|---|
| AC11, AC29 | The edits read a corrected sound that does not know them |
| AC12, AC24, "Automatic gives back the same" | The samples depend only on the file, the map and the moves. Without a move there is no `TunedSource` at all (0014) |
| AC14 | Preview and export are the same `MixWriter` with the same input |
| AC7, length | `numFrames()` is that of the recording |

### Time and memory

| 2 minutes, one thread | Container | Phone, **assumed** 10 times slower | Target |
|---|---|---|---|
| Finding the notes, 48 kHz | 0.19 s | 2 s | 10 s |
| The same, 44.1 kHz (less reduction, so more work) | 0.34 s | 3.5 s | 10 s |
| One tuned track, written | 0.06 to 0.09 s (0.03 to 0.04 without autotune) | 0.9 s, plus the 0.3 s of 0011 | 3 s |
| 8 tracks, one tuned | 0.11 to 0.17 s | 1.7 s | |
| 8 tracks, all tuned | 0.29 to 0.44 s; 0.46 s with 7 to convert | 3 to 4.6 s | None in the design |

- Too loud: the second writing doubles the time, as in 0011.
- **Longest step while finding:** one second of frames, 3 ms. The marks of a run of 10 s: 9 ms at 200 Hz, 44 ms at 1200 Hz. The path for 31 minutes: 15 ms. So a cancel waits 0.1 s on the assumed phone, 0.5 s at worst. Longest step of a mix of 8 tuned tracks: 4 ms.
- 31 minutes: 4 s here, 40 s assumed.
- **Memory:** 12 bytes for each period, 0.5 MB for the 2 minutes of the test voice, 4.5 MB for 31 minutes at 200 Hz. While finding, 5 kB more for each second.

## API

```cpp
// tune/include/muffledduck/tune/PitchMap.hpp. Library md_tune, alias muffledduck::tune, links muffledduck::core and muffledduck::dsp
namespace muffledduck::tune {
struct Note {
    std::uint32_t firstMark = 0;
    std::uint32_t endMark = 0;    ///< Without it.
    double midi = 0.0;            ///< The pitch played, for A4 = 440 Hz.
    bool joined = false;          ///< Goes on from the note before, without a break.
};
/// The periods and the notes of a recording. Plain data.
struct PitchMap {
    std::uint32_t sampleRate = 0;
    std::uint64_t numFrames = 0;  ///< Of the recording.
    std::vector<double> marks;    ///< In frames, increasing.
    std::vector<float> pitches;   ///< One for each mark, as Note::midi.
    std::vector<Note> notes;      ///< In order. Each mark is in exactly one.
    double clearSeconds = 0.0;
    double soundSeconds = 0.0;
};

// tune/include/muffledduck/tune/PitchAnalysis.hpp
/// Finds the notes of a sound, by steps. One thread at a time. Not real-time.
class PitchAnalysis {
public:
    /// `sound` outlives it. Throws std::invalid_argument: a rate outside 8000 to 192000 Hz.
    PitchAnalysis(core::ISampleSource& sound, std::uint32_t sampleRate);
    ~PitchAnalysis();
    /// One second of frames, the path, or one run of at most 10 s. True: done, and later calls do nothing. Throws what read() throws.
    [[nodiscard]] bool step();
    [[nodiscard]] float progress() const noexcept;    ///< 0 to 1, never back. 0.8 x frames done, then 0.8 + 0.2 x place in the sound.
    /// After step() gave true.
    [[nodiscard]] const PitchMap& map() const noexcept;
};

// tune/include/muffledduck/tune/TunedSource.hpp
struct NoteMove {
    float semitones = 0.0f;
    float flatten = 0.0f;         ///< 0: what is inside the note is kept. 1: a flat note.
};
/// A sound with its notes moved: same length, same timbre. Any order of reading gives the same samples. One thread at a time. Not real-time.
class TunedSource final : public core::ISampleSource {
public:
    /// Copies what it needs of the map. Throws std::invalid_argument: no sound; a map of another length; not one move for each note; marks that do not
    /// increase or are outside the sound; pitches.size() != marks.size(); notes that leave a mark out; a move above 12 semitones, a flatten outside 0 to 1, or not finite.
    TunedSource(std::unique_ptr<core::ISampleSource> sound, const PitchMap& map, std::span<const NoteMove> moves);
    [[nodiscard]] std::uint64_t numFrames() const noexcept override;
    void read(std::uint64_t first, std::span<float> out) override;   ///< Throws what the sound throws.
};
}

// bridge/include/muffledduck/bridge/PitchFinder.hpp
namespace muffledduck::bridge {
/// The notes of a recording. Worker thread, one at a time. The file is open from the first step to the last.
class PitchFinder {
public:
    /// Touches no file. The rate and the length are those of the track: a file that differs is refused.
    PitchFinder(std::filesystem::path file, std::uint32_t sampleRate, std::uint64_t recordedFrames);
    /// True: done, and the file is closed. Throws WavError (also: changed), std::system_error, std::invalid_argument; the file is then closed. No path in its own messages.
    [[nodiscard]] bool step();
    [[nodiscard]] int permille() const noexcept;
    [[nodiscard]] const tune::PitchMap& map() const noexcept;
};
}

// bridge/MixWriter.hpp, last in Sound
std::shared_ptr<const tune::PitchMap> pitch{};      ///< Null: not tuned.
std::vector<tune::NoteMove> moves{};                ///< One for each note of `pitch`. Refused by TunedSource: mix::SoundReadError.
```

- Private, in `tune/src/`: `PitchPath.{hpp,cpp}` (steps 1, 2), `PeriodMarks.{hpp,cpp}` (3, 4), `NoteSplitter.{hpp,cpp}` (5). The tests see that folder.
- `PitchFinder` reads through `FiniteSound`, as `MixWriter` does.

`bridge/jni/PitchJni.cpp`, for `com.muffledduck.app.tracks.NativePitchEngine`; same rules as `TrackJni.cpp`.

```kotlin
external fun nativeOpen(path: ByteArray, sampleRate: Int, recordedFrames: Long): Long     // 0: refused, logged
external fun nativeStep(handle: Long): Int                                                // 0 to 999: goes on; 1000: done; -1: failed, logged
external fun nativeMarks(handle: Long): DoubleArray?
external fun nativePitches(handle: Long): FloatArray?
external fun nativeNotes(handle: Long): DoubleArray?                                      // 4 for each: firstMark, endMark, midi, joined (0 or 1)
external fun nativeSeconds(handle: Long): DoubleArray?                                    // clear, sound
external fun nativeClose(handle: Long)
```

`TrackJni.cpp`: `nativeOpen` gets four arrays more after `edits`, one entry for each sound, the four of a sound null together: `marks: Array<DoubleArray?>, pitches: Array<FloatArray?>, notes: Array<DoubleArray?>, moves: Array<FloatArray?>`
(moves: 2 for each note). Refused: only some of the four, sizes that do not match, an index that is negative or not whole.

## Tests

**`tests/support/MelodySynth.hpp`**, written first. A melody is a list of notes: start, end, MIDI pitch, vibrato (cents, Hz), scoop (cents, seconds, a cosine). Two notes without a gap are joined by a slide of 30 ms (a cosine).

| Sound | How |
|---|---|
| Voice | Computed at 4 times the rate. Flow of one period, `p` from 0 to 1: `0.5 (1 - cos(pi p / 0.4))` up to 0.4, `cos(pi/2 (p - 0.4) / 0.16)` up to 0.56, then 0. Source: its difference, times rate / 4000, plus noise `0.02 (0.3 + flow)`. Each period: length × (1 + 0.003 random), level × (1 + 0.03 random), normal numbers. Then four resonators one after the other, `y = b x + 2 r cos(w) y1 - r² y2`, `r = exp(-pi B / rate)`, `b` for a gain of 1 at 0 Hz: 700, 1220, 2600, 3500 Hz, `B` 80, 90, 120, 150. Two one-pole low-passes (0.45), mean of 4. Phrases start and end over 15 ms |
| Sax | 24 partials below 10 kHz, level `(0.35 + exp(-((f - 550) / 400)²)) / (1 + (f / 1100)²)`, phase `0.7 k²`, plus low-passed noise. 30 ms |
| Guitar | 25 partials below 9 kHz at `k f sqrt((1 + B k²) / (1 + B))`, `B` 6e-5, level `|sin(0.18 pi k)| / k^1.3 × exp(-t (0.8 + 0.35 k f / 200))`; 4 ms of noise at the start; damped in 20 ms after its end |

All at a peak of 0.5, with noise of 0.0003 added. Random numbers from `std::mt19937` with a normal distribution of our own (`std::normal_distribution` differs between compilers).

**`tests/support/PitchMeter.hpp`**, not the code under test: every 5 ms, the lag near a multiple of the expected period (about 10 ms) with the best normalized correlation, with a parabola, over `max(2 periods, 8 ms)`; the mean in cents. On these sounds it is right within 3.2 cents.

| What | Measured | Test |
|---|---|---|
| **AC3.** Scale of 8 notes, 10 to 40 cents off, three sounds; low, middle, high; joined or 80 ms apart; 8, 44.1, 48, 96 kHz: 66 cases | 0.8 cent. 8 notes each time | **3 cents, 8 notes** |
| Notes of 0.3 s | 0.8 cent | 3 |
| Joined scales of AC3, voice and sax, slides of 30 ms: phrases | One for each scale, at every rate | One phrase: every note but the first is `joined` |
| The same voice with an "s" of 50 ms between the notes | One phrase for each note | The same |
| End of a note: voice, D2 to B♭5, notes of 0.4 s with 80 and 150 ms of silence between them. The last 5 distances between marks, against the period **that was synthesized** (not the one found) | At most 1.22 times longer or shorter (8.9 without the limit of 2.5) | 1.4 times |
| No octave error: held notes of the test voice (700, 1220, 2600, 3500 Hz), of the same with a first formant of 595 and of 805 Hz, and of the vowels a (730, 1090, 2440, 3400), i (270, 2290, 3010, 3600), u (300, 870, 2240, 3300), o (450, 800, 2500, 3400), e (530, 1840, 2480, 3500). 38 to 82 by quarter tones, 44.1 kHz. The path, against the pitch synthesized | No frame further than 2 semitones | The same. The test voice from 63 to 67 also at 8, 48 and 96 kHz |
| Marks on a steady tone, 44.1 to 96 kHz | Up to 440 Hz: 0.4% of a period from a fixed grid after 1 s. Above, the error of each step adds up (6% after 1 s at 988 Hz) | Up to 441 Hz: 0.5% from the grid. Above: 0.5% from one mark to the next |
| Noise at -40, -30, -20 dB under the sound; simulated echo of 0.3 and 0.6 s | 1.9 cents, 8 notes | 4 (noise only) |
| **AC5.** Vibrato ±50 and ±100 cents, 4.5 to 7 Hz, 35 cents off, move only | One note. Width 99 to 101%. Mean 1.3 cents (±50), 3.0 (±100) | One note, 95 to 105%, 3 and 5 cents |
| **AC6.** The same, `flatten` 1 | ±3.3 cents (±50), ±6.2 (±100) | ±6, ±10 |
| **AC27.** One of three joined notes moved by ±2, ±3, ±5 | 0.5 cent. Notes before: same samples. Notes after: 0.13 cent | 3; `==`; 2 |
| **AC28.** Move 0 beside a moved note | 0.1 cent | 2 |
| **AC7.** 80 guitar melodies (D2 to E5, steps of 0, 1, 2, 5), moved by 0, ±2, ±5: the largest rise of the energy of the differences over 2 ms | Under 0.25 ms (1.8 before short gaps were filled). 8 notes each time, also on one pitch | 5 ms |
| Start of a phrase, voice and sax: half of the level, over 15 ms | 3.3 ms. No false attack | 7 ms |
| **AC8.** Formants of the voice (jitter 0.002, little breath), moved by exactly 2 semitones, up and down, at 48 kHz: `43 + 0.5 i`, `i` a whole number from 0 to 34, 70 cases. **All together**, 200 to 4200 Hz | 2.0% at most, median 0.5% | 3% in every case |
| **AC8.** The same 70 cases, **first two formants alone**, 350 to 1700 Hz | Median 1.0%. 5 cases over 5%, the worst 6.75% (C4 moved down) | Median 2% at most; 8 cases at most over 5%; none over 8.5% |
| The same two, moved by 5 semitones | All together: median 0.3%, 3 cases of 70 over 3%, the worst 9.0% (59.5 moved up). First two: median 1.5%, 6 cases over 5%, the worst 6.75% | None |
| **AC8.** Noise and silence after 4 s of notes | Same samples | `==` |
| Level of the voice moved by 2, by 5 | -1.1 to +0.1 dB, -1.4 to +0.4 dB | 2 dB, 2.5 dB |
| Clicks: largest difference between two samples, against that of the recording | 1.00 times | 1.2 |
| **AC11.** Blocks of 1, 77, 1000, 48000, and backwards | Same samples | `==` |
| **AC16.** White noise, 20 colored noises (100 s), silence | No note | No note |
| 4 s of notes, then 6 s of noise / 2 s | 40% clear / 66% | Below 50 / above 50 |
| 20 syllables with an "s" between them | 20 notes, 74% clear | 20 notes, above 60% |

- **Formants, how to measure:** levels of the harmonics of the result, in dB (4 bins on each side, FFT of 8192, Hann). Reference: the levels of the same voice synthesized at 40 Hz, linear between its harmonics. Look for the stretch of the frequency axis, from 0.8 to 1.25,
  that leaves the smallest variance of the differences. The stretch, minus 1, is the error. The same measure on a voice synthesized at the target pitch gives up to 0.8% for all together, but 3 to 5% for the first two alone: at C4 that band holds only 5 or 6 harmonics.
  **Why a count, and not one limit, for the first two:** the row must fail for a real fault. Fade from 0: 10 cases over 5%, the worst 8.75%. Marks 0.2 period early: 11, 9.5%. Fade from 0.7: 7.8% all together. Formants not kept at all: 69 cases, median 11.5%.
- `md_tests_bridge`: `PitchFinder` gives the map of `PitchAnalysis`; changed, missing, damaged file; it can be deleted after the last step and after a failure; `permille` never goes back. `MixWriter`: a tuned sound with a cut in the middle of a note, a trim and two fades equals `editedSound(TunedSource)` bit for bit at 0 dB;
  a range equals the same part of the whole; a wrong number of moves gives the index.
- No time limit in a C++ test: the dev preset is not optimized. Keep the sounds under 6 s.

## What is not proven

- **Any real voice, sax or guitar.** Not covered by synthetic sounds: breathy or creaky voice, growl, voiced consonants ("v", "z", "m"), strings that ring together, clicks of keys and frets, a real room, a second person in the background. Only AC22 decides.
- **Speed on a phone:** the factor 10 is an assumption, as in 0008 and 0011.
- **Formants: the 5% of AC8 holds for all of them together, not for the first two taken alone.** At some pitches these are up to 6.75% off for the test voice, about one semitone; without any care for formants it would be 12%, everywhere. Published thresholds of hearing are about 2 to 3% for a first formant and 1 to 1.5% for a second (Kewley-Port and others, known from a summary, the articles were not read): such a note may sound like a slightly different vowel when compared with the original.
  The errors go both ways, with a median of 0.5% at most: it is no steady change of the timbre. Four other vowels (first formants 300, 450, 530, 730 Hz), moved by 2: all together, 3 cases of 280 over 5%, all for the "o", the worst 8.5%; the first two alone, 56 of 280, the worst 15.5%, where the measure itself is off by up to 8%.
  The likely cause is the method: a grain holds about two periods, so neighbouring harmonics share one level. The phase vocoder with an envelope does no better on the first two (10 cases of 70 over 5%, the worst 13%). Moving only what is left after a linear prediction might; not tried, as it needs a filter with a memory, against reading in any order.
- **Octaves, what is left on synthetic sounds.** *An octave up:* an "a" with a first formant of 840 Hz, just under the second (1090 Hz), near 68.25 (A♭4); with more noise or a vibrato, up to 68.5. *An octave down or more:* very high notes whose period has few samples. From 22 kHz up, only a guitar at 48 and 96 kHz, near 87.5 (between D♯6 and E6), in 1 of 67 pitches.
  At 8 and 11 kHz, some notes from 75.5 (D♯5) up: 1 of 67 pitches for the voice, 3 for the sax, 7 for the guitar at 8 kHz. The first cost did not have these, but a phone or a PC records at 44.1 or 48 kHz.
- **At 8 kHz, high joined notes:** a guitar from 69 (A4) with notes of 0.3 s is read up to 5.7 cents off (review of 007-02). With notes of 0.5 s, within 2.5 cents. AC3 is not guaranteed there; a phone or a PC records at 44.1 or 48 kHz.
- **Chords:** four strummed chords out of five gave no note. The fifth, D3 A3 D4 F♯4, gave one clear note for 96% of the time: its strings are harmonics of one low D. No detector of a single pitch can tell.
- If AC22 fails on one instrument: first look at the map, then change `0.45`, `0.04` (step 1), `0.7` (step 2, short gaps) or `6` (step 5). They are the settings with the most effect on what counts as a note.

## Parts that can be built in parallel

The Kotlin data and rules do not wait for `tune/`. See the [tasks of 0014](0014-autotune-in-the-app.md#tasks).

## Consequences

- No new dependency. A new library: `affected.py` reads it from the CMake files.
- Two joined notes are found as two only if they were played far enough apart: 70 cents for notes of 0.3 s, 60 for 0.5 s. Below that they look like one unsteady note.
- The marks of a high note drift slowly against the wave: up to 2 periods in 9 s at 44.1 kHz. `TunedSource` only needs neighbouring marks to agree. Moved by 2 semitones, the pitch stays within 0.2 cent; the level of single harmonics changes slowly, by up to 6.5 dB at B5.
- Some wide joined steps still have a gap of 30 to 90 ms left as played: with a slide of 100 ms, 7 in 100 for 5 semitones, 16 in 100 for 7.
- A note held for more than 10 s is several notes, with one period in each cut that is a little irregular.
- The map belongs to a version of this code. What the user saves (0014) is placed by time, so a better detection later does not break it.
- Unmix, or a transcription, can use `PitchAnalysis` as it is.
