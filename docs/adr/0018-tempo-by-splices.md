# 0018: The tempo changes by skipping or repeating a few milliseconds where it is least heard

- **Status:** Proposed
- **Date:** 2026-12-25
- **Feature:** 008-sound-tools, part 3
- **Design doc:** [008-sound-tools](../design/008-sound-tools.md)

The sound side of **Tempo**. [0016](0016-sound-tools.md) has its place above the edits, the file, the objections and the tasks (14 to 19).

## Context

- Same pitch, 70 to 150%, any sound: voice, chords, drums, a whole band. Up to 5% is the case of the request.
- `MixWriter` reads any range, in any order, and preview and export must be the same samples.
- The app is an APK given to users, from a repository without a license file.

**How the figures were found.** Container (x86-64, clang `-O2`, one thread), throwaway prototype of this design. Drums, a strummed guitar, a piano, a saxophone, a bass and a band of four were played by FluidSynth from the FluidR3 sound bank (sampled instruments), 17 s each, once at 100% **and once at each other tempo**: that second one is what a perfect stretch would sound close to.
**No real recording, no phone, and nobody listened.**

## Options

| Option | License, size, Android, maintenance | Verdict |
|---|---|---|
| **Splices, our own**: the recording is copied as it is, and jumps a few ms where both sides match | About 300 lines (estimate), no dependency | **Chosen** |
| [Signalsmith Stretch](https://raw.githubusercontent.com/Signalsmith-Audio/signalsmith-stretch/main/README.md), phase vocoder | MIT. Headers only, 35 kB of source and 106 kB of its FFT library. Android not mentioned. Its page advises 0.75 to 1.5 times. Activity not checked: GitHub's pages are blocked here | **The fallback.** Equal by measure, slower, and a stream: to read a range it must start before it, and the samples depend on where |
| [Rubber Band](https://raw.githubusercontent.com/breakfastquay/rubberband/default/README.md) 3.3 | **GPL 2 or later, or a paid license.** 335 kB installed (Debian, x86-64). Android not mentioned in its README. Its site could not be reached: no price | Rejected. See below |
| SoundTouch 2.3.2 | **LGPL 2.1** (Debian's copyright file; its own site could not be reached). 193 kB installed | Rejected: no better, and see below |
| [Bungee](https://raw.githubusercontent.com/bungee-audio-stretch/bungee/main/README.md), phase vocoder | MPL 2.0. Needs Eigen and PFFFT. Prebuilt for Android | Not tried: two more dependencies, for a method already measured twice |
| A phase vocoder of our own | None | Rejected: every frame depends on all those before (0013), and attacks need special care |
| PSOLA (0013) | Ours | Rejected: needs one clear note at a time |

**What the licenses would imply** (a reading, not legal advice):

- **GPL:** giving out the APK obliges us to give the source of the *whole* app under the GPL. The README of Rubber Band says so, and forbids Apple's store without the paid license.
- **LGPL:** the app keeps its own license, but the user must be able to replace the library by a changed one: a separate `.so`, or our object files to link again. Plus its text and a notice in the app.
- **MPL:** only changes to its own files must be published. **MIT:** a notice in the app.

### Measured

Distance to the sound played at that tempo: mean difference of levels, 80 bands and 43 ms, then 20 bands and 5 ms, six sounds. **Smaller is better**; a difference under about 0.05 means nothing. Then the mean error of the attacks of the drums.

| | 95, 97, 103, 105% | 90, 110% | 70, 130% | Drums, 95 to 105% | 2 minutes |
|---|---|---|---|---|---|
| **Splices** | 0.69 dB, 1.63 dB | 0.93, 1.85 | 1.64, 2.52 | 3.1 ms | 0.18 to 0.45 s |
| Signalsmith | 0.68, 1.62 | 0.92, 1.86 | 1.64, 2.56 | 2.5 ms | 0.7 to 2.1 s |
| Rubber Band, finest | 0.78, 1.69 | 1.02, 1.87 | 1.76, 2.60 | 2.3 ms | 4.5 s |
| SoundTouch | 0.77, 1.82 | 0.99, 1.97 | 1.69, 2.52 | 4.7 ms | 0.3 s |

| Splices alone | Measured |
|---|---|
| Pitch of a steady note, 49 to 3000 Hz, 70 to 150% | 0.7 cent. At 41 Hz: 6 cents at 70%, 10 at 150%, 0.1 from 90 to 110% |
| 238 clicks over 2 minutes, 70, 97, 103, 150% | Within 1.3 ms. None lost |
| Distance from the ideal place, any sound | 12.6 ms from 90 to 110%; up to 23 at 70 and 150% |
| Three held sines, level over 20 ms | Lowest -0.6 dB at 95 and 103%, -0.8 at 110%, -1.4 at 130% (-0.5 before) |
| Splices in 1 second of sound | 2 at 3%, 7 at 10%, 20 to 35 at 70 and 150% |

**Why it does well here:** at 3% the recording is left alone for half a second at a time, so attacks, chords and the room are the recording itself. The weak point is the opposite of a vocoder's: a dense mix has no good place to jump. There the two sides match by 0.67 to 0.75 on average (1 is perfect; 0.997 for a melody).

## Decision

```
tempo/  (new library, depends on core)  TempoSource: sound + tempo -> sound. No file, no thread, no UI
edits ─► [TempoSource] ─► [ResampledSource] ─► MixSource
```

At 100% there is no `TempoSource`: the samples are those of the track. Not real-time: it allocates and blocks on the disk, on `audio-control`.

### The plan

A **splice** is `at`, a frame of the result, and `shift`: from there on, the result at `n` is the sound at `n + shift`. With `r = tempo / 10000`, the ideal place is `r n`. The **error** `e(n) = sign (n + shift - r n)`, `sign` = +1 above 100% and -1 below, falls from one splice to the next; each splice raises it.

`fs` = the rate, `E` = 12.5 ms, `slope = |r - 1|`, `fade = min(30 ms, 0.45 E / slope)`. The length is `N = round(frames * 10000 / tempo)`. Start with `shift = 0`, no splice.

1. **The next splice** is at `q`, from `previous at + fade / 2 + max(1.1 fade, 4 ms)` (from 0 for the first: `max(1.1 fade, 4 ms)`) to the `deadline`, the last frame where `e >= -E`; of that stretch, at most the last 4 s. One `q` every 10 ms. The deadline is after `N`: finished.
2. For each `q` and each jump `L`, from 4 ms to `E - e(q)`, in frames of the sound reduced to `D = max(1, fs / 12000)` (the filter of 0013, step 1): compare the 24 ms around `a = q + shift` with those around `b = a + sign L`: `c` = normalized correlation, `u = |Ea - Eb| / (Ea + Eb)`, `Ea`, `Eb` their energies. Take the lowest

```
cost = (1 - c + 0.5 u) * (0.1 + min(1, sqrt(mean of the 24 ms / mean of the 2 s before the deadline)))      bad matches cost less where it is quiet
     + 0.05 * (E - e(q) - L) / (2 E)                                                                        rather a long jump than two
     + 4      if an attack is between min(a, b) - fade/2 - 2 ms and max(a, b) + fade/2 + 4 ms               never lost, never doubled
     + 2 (x / E)²   x: the error at the first attack after that, if it is still above -E                    attacks fall in time
```

3. **At the full rate**, take the `L` within `D` frames with the best `c`. Keep `max(0, c)` as `match`.
4. Without any candidate: at the deadline, `L = E`.

**Attacks:** `z[k]` = the mean of `(x[n] - x[n-1])²` over blocks of 1.5 ms from frame 0. Block `k` is one if `z[k] > 5 * (mean of the 10 blocks before) + 0.02 * (mean of the 20 whole tenths of a second before) + 1e-10`.

- **Every mean is over fixed blocks counted from frame 0**, never a running sum: the plan then depends only on the sound and the tempo, and can go on from any of its splices.
- **The plan is made from the start of the sound up to what is read**, by pieces of 5 s of sound: a step stays short (15 ms here, 0.15 s assumed), and a preparation can be abandoned.

### Reading

Between splices: a copy. Within `fade`, centered on `at`, `v = (i + 0.5) / fade`, `g = 0.5 - 0.5 cos(pi v)`: `(1 - g) x(n + old) + g x(n + new)`, divided by `sqrt(g² + (1 - g)² + 2 g (1 - g) match)`, which keeps the loudness. Silence outside the sound. The last 5 ms fade out, as the place of the end can be `E` away (not in the prototype).

### Splices are kept

- Making the plan is 90% of the work, and depends on nothing that is heard of the other tracks. `NativeTrackEngine` keeps the last 16 plans in memory, by file, edits, tuning and tempo, also those of an abandoned preparation: some kB each. So moving, muting or levelling a track costs what it does today.
- They are not saved, and are never needed for a right result: only for speed.

| ▶, tracks of 2 minutes, all at once | Container | Phone, **assumed** 10 times slower |
|---|---|---|
| One stretched track | 0.2 to 0.5 s | 2 to 5 s |
| Eight, eight times the figure of one | 1.5 to 3.6 s | 15 to 36 s |
| Eight again, one of them changed (estimate) | 0.4 to 0.9 s | 4 to 9 s |

## API

```cpp
// tempo/include/muffledduck/tempo/TempoSource.hpp. Library md_tempo, alias muffledduck::tempo, links muffledduck::core
namespace muffledduck::tempo {
inline constexpr std::uint32_t kSameTempo = 10000;                    ///< Hundredths of a percent.
inline constexpr std::uint32_t kSlowest = 7000;
inline constexpr std::uint32_t kFastest = 15000;
struct Splice { std::uint64_t at = 0; std::int64_t shift = 0; float match = 1.0f; };
struct SplicePlan { std::vector<Splice> splices; std::uint64_t until = 0; };   ///< Complete for the frames of the result before `until`.

/// A sound slower or faster, at the same pitch. Any order of reading gives the same samples. One thread at a time. Not real-time.
class TempoSource final : public core::ISampleSource {
public:
    /// `known`: a plan of the same sound and tempo, or part of one. Throws std::invalid_argument: no sound, a rate outside 8000 to 192000,
    /// a tempo outside the limits, a plan whose splices do not increase or lead more than 50 ms from the ideal place.
    TempoSource(std::unique_ptr<core::ISampleSource> sound, std::uint32_t sampleRate, std::uint32_t tempo, SplicePlan known = {});
    [[nodiscard]] std::uint64_t numFrames() const noexcept override;  ///< round(frames * 10000 / tempo)
    /// Plans up to 5 s more. True: everything before `end` is planned. Throws what the sound throws.
    [[nodiscard]] bool plan(std::uint64_t end);
    void read(std::uint64_t first, std::span<float> out) override;    ///< Plans what is missing. Throws what the sound throws.
    [[nodiscard]] const SplicePlan& splices() const noexcept;
};
}

// bridge/MixWriter.hpp, last in Sound
std::uint32_t tempo = tempo::kSameTempo;
tempo::SplicePlan splices{};
// MixWriter: step() first calls plan() for what the next second needs, and gives More while one is not ready.
[[nodiscard]] const tempo::SplicePlan& splices(std::size_t sound) const;      ///< At any time, also after Done or a failure.
```

```kotlin
// TrackJni: nativeOpen gets, last, tempos: IntArray and plans: Array<DoubleArray?> (until, then at, shift, match for each splice); new:
external fun nativeSplices(handle: Long, sound: Int): DoubleArray?            // read by Writing.close()
data class MixPart(/* last */ val tempo: Int = 10_000)                        // a track alone plays its own file only at 10 000
// TimeLine.kt
fun heard(ticks: Long, tempo: Int): Long                                      // rounded(ticks * 10000, tempo). After ticks(frames, rate): in one step it would overflow
fun recorded(ticks: Long, tempo: Int): Long                                   // rounded(ticks * tempo, 10000)
// Placing.kt
fun tempo(track: Track, wanted: Int): Int                                     // 7000 to 15000, and so that it ends at LONGEST at the latest
// TempoTool.kt. Main thread, no file
internal class TempoTool(window: ToolWindow) { fun open(); fun set(tempo: Int, use: Any?); fun close() }
internal object Tempos { fun parsed(typed: String): Int?; fun text(tempo: Int): String; fun dragged(track: Track, from: Long, to: Long): Int }
```

A frame turned into ticks and back is the same frame at every rate up to 192 kHz: the two roundings are under 1.3 ticks, and a frame has 147.

## Tests

`md_tests_tempo`, with the sounds of `MelodySynth.hpp`, clicks and noise, under 6 s each but where said:

| What | Measured | Test |
|---|---|---|
| Length, 70 to 150%, 8 to 192 kHz | Exact | `==` |
| AC27: steady notes of 55 to 1400 Hz, at the six tempos | 0.7 cent | 3 cents |
| AC28: clicks every 0.5 s for 2 minutes, at 8 kHz | 1.3 ms, at 48 kHz | 5 ms, each there once |
| `n + shift` from the ideal place, 90 to 110%; the others | 12.6 ms; 23 ms | 13; 30 |
| Three held sines at 95 and 105%: lowest level over 20 ms | -0.6 dB | -1.5 dB |
| Clicks: largest step between two samples of a melody, against its own | Not measured | 1.3 times |
| Blocks of 1, 77, 1000, backwards; a plan cut in two; a plan given back | Same by construction | `==` |
| 100.01% over 10 s; silence; a sound shorter than 50 ms; each refusal | | No splice; silence; the length |

- `md_tests_bridge`: a stretched, edited and tuned sound equals `TempoSource(editedSound(TunedSource))` bit for bit at 0 dB; a range equals the same part of the whole; a kept plan changes no sample; a file that fails while planning gives its index.
- `PT/tracks/`: AC26, AC29 to AC31, AC33, AC34; frame to ticks to frame for every usual rate and tempo.
- **By ear, before the screens are built (task 14):** `muffledduck stretch` on the PO's own takes, at 95, 97, 103, 105, 110%. **If chords or drums are not good enough at 5%:** Signalsmith is tried in the same command, and this ADR is replaced. Everything else of part 3 stays.

## Consequences

- No new dependency and no license to respect.
- **Unknown:** the ear's verdict, real rooms, every time on a phone.
- The phone and the PC may round a match differently and choose another splice: a project can differ by a few inaudible jumps between them, never on one device.
