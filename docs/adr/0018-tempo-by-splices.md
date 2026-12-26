# 0018: The tempo changes by skipping or repeating a few milliseconds where it is least heard

- **Status:** Accepted by the PO on 2026-12-25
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
| **Splices** | 0.69 dB, 1.63 dB | 0.93, 1.85 | 1.65, 2.55 | 3.1 ms | 0.18 to 0.45 s |
| Signalsmith | 0.68, 1.62 | 0.92, 1.86 | 1.64, 2.56 | 2.5 ms | 0.7 to 2.1 s |
| Rubber Band, finest | 0.78, 1.69 | 1.02, 1.87 | 1.76, 2.60 | 2.3 ms | 4.5 s |
| SoundTouch | 0.77, 1.82 | 0.99, 1.97 | 1.69, 2.52 | 4.7 ms | 0.3 s |

| Splices alone | Measured |
|---|---|
| Pitch of a steady note, 49 to 3000 Hz, 70 to 150% | 0.7 cent. At 41 Hz: 6 cents at 70%, 10 at 150%, 0.1 from 90 to 110% |
| 238 clicks over 2 minutes, 70, 97, 103, 150% | Within 1.3 ms. None lost |
| Distance from the ideal place, eight sounds, twelve tempos | **12.6 ms of the recording at every tempo.** In the time heard, divide by the tempo: 18.0 ms at 70%, 14.0 at 90%, 11.4 at 110%, 8.4 at 150% |
| Three held sines, level over 20 ms | Lowest -0.6 dB at 95 and 103%, -0.8 at 110%, -1.4 at 130% (-0.5 before) |
| Splices in 1 second of sound | 2 at 3%, 7 at 10%, 20 to 35 at 70 and 150% |

**Why it does well here:** at 3% the recording is left alone for half a second at a time, so attacks, chords and the room are the recording itself. The weak point is the opposite of a vocoder's: a dense mix has no good place to jump. There the two sides match by 0.67 to 0.75 on average (1 is perfect; 0.997 for a melody).

**The unit, and a correction.** The first version of this ADR gave 23 ms at 70 and 150%, without saying that it was time *in the recording*: 33 ms heard at 70%. It was also measured only just after each splice. Just before the next one it reached 31 ms of the recording (35 heard at 70%, on a voice), because a short jump could leave too little for the shortest wait to the next splice. The smallest jump of step 2 now prevents that, and the figures above are the largest anywhere. The quality is the same within 0.03 dB on average; at 70 and 130%, the attacks of the voice and the sax are about 3 ms further from their place.

## Decision

```
tempo/  (new library, depends on core)  TempoSource: sound + tempo -> sound. No file, no thread, no UI
edits ─► [TempoSource] ─► [ResampledSource] ─► MixSource
```

At 100% there is no `TempoSource`: the samples are those of the track. Not real-time: it allocates and blocks on the disk, on `audio-control`.

### The plan

A **splice** is `at`, a frame of the result, and `shift`: from there on, the result at `n` is the sound at `n + shift`. With `r = tempo / 10000`, the ideal place is `r n`. The **error**, in frames of the recording, `e(n) = sign (n + shift - r n)`, `sign` = +1 above 100% and -1 below, falls from one splice to the next; each splice raises it.

`fs` = the rate, `E` = 12.5 ms, `slope = |r - 1|`, `fade = min(30 ms, 0.45 E / slope)`. The length is `N = round(frames * 10000 / tempo)`. Start with `shift = 0`, no splice.

1. **The next splice** is at `q`, from `previous at + fade / 2 + max(1.1 fade, 4 ms)` (from 0 for the first: `max(1.1 fade, 4 ms)`) to the `deadline`, the last frame where `e >= -E`; of that stretch, at most the last 4 s. One `q` every 10 ms. The deadline is after `N`: finished.
2. For each `q` and each jump `L`, from `max(4 ms, slope * (fade / 2 + max(1.1 fade, 4 ms)) - E - e(q))` to `E - e(q)` (the lower limit keeps the error above `-E` until the next splice is possible), in frames of the sound reduced to `D = max(1, fs / 12000)` (the filter of 0013, step 1): compare the 24 ms around `a = q + shift` with those around `b = a + sign L`: `c` = normalized correlation, `u = |Ea - Eb| / (Ea + Eb)`, `Ea`, `Eb` their energies. Take the lowest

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

- Making the plan is 90% of the work, and depends on nothing that is heard of the other tracks. `SplicePlans` keeps the last 16 in memory, by file, edits, tuning and tempo, also incomplete ones: about 70 kB for 2 minutes at 70%, 5 kB at 97%. So moving, muting or levelling a track costs what it does today.
- It is used from `audio-control` and from the worker below: a plain Kotlin lock, held only to read or replace an entry. No real-time code is near it.
- Plans are not saved, and are never needed for a right result: only for speed.

### Splices are prepared before ▶

`SpliceSearch` makes the plans ahead, one track at a time, on `workDispatcher`, as `NoteSearch` finds the notes. Never on `audio-control`, which a take needs.

| Question | Answer |
|---|---|
| **When** | 0.3 s after the last change of the window, if it is **idle**: no take, playback, preparation, export, save or opening. So after a tempo is released, and after a project has opened and its notes are found |
| **What** | The tracks that are heard (not muted) with a tempo other than 100%, the chosen one first, if their plan is not complete |
| **It gives way** | Anything that ends the idle state gives it up: a take, **▶**, an export, a save, closing. It stops at the end of its step of 5 s of sound (15 ms here, 0.15 s assumed on a phone). A take, **▶** and an export do not wait for it. **After a save is asked or the window is emptied**, `audio-control` waits for that one step before it touches a file: on Windows a file that is held cannot be replaced or deleted. A take asked in that moment starts up to one step later, and shows **Starting** meanwhile. It starts again when the window is idle |
| **▶ meanwhile** | Each step puts the plan so far in `SplicePlans`. **▶** goes on from there: at most one step is done twice |
| **Out of date** | Another tempo, edit or autotune is another key: the work is given up and what was done is lost, at most the plan of one track |
| **Cost** | The work that **▶** would do, earlier: 0.2 to 0.4 s of one core here for 2 minutes, 2 to 4 s assumed on a phone, for each tempo released and left for 0.3 s. **The real waste:** a project opened and never played, once, 15 to 30 s of one core for eight stretched tracks |
| **Battery** | Not measured. One core for the seconds above, then nothing: no timer, no loop. The app has no signal that it went to the background, so a search under way then ends by itself |
| **Failure** | One log line, without a name. **▶** tells the user, as today |

A held **−** **+**, the slider and a drag count once, at the release. While something plays, a new tempo is prepared at once by the restart of the preview, so nothing is done ahead.

### The wait

| ▶, tracks of 2 minutes, all at once, nothing prepared | Container | Phone, **assumed** 10 times slower | Target |
|---|---|---|---|
| One stretched track | 0.2 to 0.5 s | 2 to 5 s | 5 s |
| Eight, eight times the figure of one | 1.5 to 3.6 s | 15 to 36 s | **20 s** |
| Eight, their plans on 4 threads (plans alone: 1.4 to 1.9 s became 0.4 to 0.8 s, 2.3 to 3.9 times faster) | 0.5 to 1.4 s (estimate) | 5 to 14 s | |
| Eight again, one of them changed (estimate) | 0.4 to 0.9 s | 4 to 9 s | None |

- **The 4 threads are built in part 3 if the PO's phone needs more than 20 s** (task 22): eight tracks of 2 minutes at 97%, the project just opened, **▶** at once. `MixWriter::step()` then calls `plan()` for up to 4 sounds, each on a `std::thread` that ends within the step, and rethrows the first failure. Nothing else changes, and no sample does. They speed up several tracks, not one. The search ahead stays on one thread.
- **"Preparing the sound… 40%"**, after 1 s. `permille()` = `(9 planned + written) / (9 to plan + 2 to write)`, in frames, over all the stretched sounds: the plan is 90% of the work. Only the plans that this writing still has to make are counted, not those that are kept. The mix counts twice, as one that does not fit is written again; when it fits, the percentage jumps to the end. It never goes back.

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
    /// a tempo outside the limits, a plan whose splices do not increase or lead more than 14 ms of the recording from the ideal place.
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
[[nodiscard]] int permille() const noexcept;                                  ///< 0 to 1000. Never goes back.

// bridge/SplicePlanner.hpp. The plan of one sound, ahead. Any one thread. Not real-time
class SplicePlanner {
public:
    explicit SplicePlanner(MixWriter::Sound sound);                           ///< Touches no file. start and levelDb are ignored. Throws std::invalid_argument
    [[nodiscard]] bool step();                                                ///< Opens the file at the first call; 5 s of sound. True: complete, file closed. Throws mix::SoundReadError
    [[nodiscard]] const tempo::SplicePlan& splices() const noexcept;
};
```

```kotlin
// TrackJni: nativeOpen gets, last, tempos: IntArray and plans: Array<DoubleArray?> (until, then at, shift, match for each splice); new:
external fun nativeSplices(handle: Long, sound: Int): DoubleArray?            // read by Writing.close()
external fun nativePlanOpen(/* one sound, as in nativeOpen */): Long; external fun nativePlanStep(handle: Long): Int    // 0 more, 1 complete, -1 failed, logged
external fun nativePlanSplices(handle: Long): DoubleArray; external fun nativePlanClose(handle: Long)
interface MixWriting { val permille: Int }                                    // added
interface TrackEngine { fun planning(part: MixPart): Planning? }              // added. Any thread. Null: nothing to plan, or refused
interface Planning { fun step(): Boolean?; fun close() }                      // true: complete; null: failed. Each step fills SplicePlans
internal class SplicePlans { fun of(part: MixPart): DoubleArray?; fun keep(part: MixPart, plan: DoubleArray) }   // any thread. The more complete one stays
// SpliceSearch.kt. Main thread; works on workDispatcher
internal class SpliceSearch(/* as NoteSearch, with engineDispatcher in place of postToMain */) {
    fun follow(idle: Program?)                                                // null: give up. The same program again: nothing
    fun release()                                                             // what is asked of engineDispatcher from now on finds no file held
}
// TracksState: preparing: Int? = null                                        // percent, from 1 s after ▶ until the sound starts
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
| `n + shift` from the ideal place, **at every frame**, all tempos, in time of the recording | 12.6 ms | 13 ms (18.6 heard at 70%) |
| Three held sines at 95 and 105%: lowest level over 20 ms | -0.6 dB | -1.5 dB |
| Clicks: largest step between two samples of a melody, against its own | Not measured | 1.3 times |
| Blocks of 1, 77, 1000, backwards; a plan cut in two; a plan given back | Same by construction | `==` |
| 100.01% over 10 s; silence; a sound shorter than 50 ms; each refusal | | No splice; silence; the length |

- `md_tests_bridge`: a stretched, edited and tuned sound equals `TempoSource(editedSound(TunedSource))` bit for bit at 0 dB; a range equals the same part of the whole; a kept plan changes no sample; a file that fails while planning gives its index; `permille` never goes back; `SplicePlanner` gives the plan of `MixWriter`, `==`, also abandoned and taken over.
- `PT/tracks/`: AC26, AC29 to AC31, AC33, AC34; frame to ticks to frame for every usual rate and tempo. `SpliceSearch`, each row of its table: given up by a take before its next step, never on `audio-control`, five changes in 0.3 s give one search, muted tracks left alone, a plan half made is used by **▶**.

### The PO listens (task 14, before any Tempo screen)

The PO works from the phone and from cloud sessions, without a PC. **The same takes serve the trial of the beats, in the same round:** [0019](0019-automatic-tempo.md#the-trial-together-with-that-of-task-14) asks for 1 to 2 minutes each, and for two takes of one song.

1. **The PO gives** three takes, 30 s or more each, shared from the **Record** tab as WAV and attached to the session: a voice or a sax; a guitar or a piano with **chords**; something with **drums**, or a whole band. Better still, two takes of one song at slightly different tempos.
2. **The session runs** `muffledduck stretch IN.wav FOLDER [--tempo 95,97,103,105,110] [--from 0] [--seconds 30]`. It writes, for `sax.wav`:

| File | What |
|---|---|
| `sax 100.wav` | The same 30 s, as recorded: listen to it first |
| `sax 095.wav`, `097`, `103`, `105`, `110` | The same 30 s of the recording, slower or faster |

   24 bits, mono, at the rate of the take, about 4 MB each: any phone plays them. If one would pass the maximum, all the files of the take are turned down alike. It prints, for each, the number of splices and the time taken. Errors: exit code 1 and one line; a file that is there is not replaced.
3. **The PO gets them back** as attachments in the session, and answers for each take and tempo: *not heard*, *heard but fine*, *not good*.

- **The repository is public. No take, nor any file made from one, goes into git, a CI artifact or a CI log**: only the scratchpad of the session.
- **To check first, with one file:** that the PO's app attaches a WAV and plays the one it gets. Not tried here.
- **Accepted:** nothing is *not good* from 95 to 105%. **Otherwise** Signalsmith is tried in the same command with the same takes, and this ADR is replaced. Everything else of part 3 stays.

## Consequences

- No new dependency and no license to respect.
- **Unknown:** the ear's verdict, real rooms, every time on a phone.
- The phone and the PC may round a match differently and choose another splice: a project can differ by a few inaudible jumps between them, never on one device.
