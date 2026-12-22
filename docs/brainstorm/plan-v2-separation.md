# Plan v2: Split an audio file into tracks

*Status: **brainstorm, nothing implemented** (2026-12-22). This is block C ("Separate") of
[music-app-brainstorm.md](music-app-brainstorm.md). Project rules still apply:
[ARCHITECTURE.md](../ARCHITECTURE.md), [ENGINEERING.md](../ENGINEERING.md).*

---

## 1. Goal and decisions

**Goal:** give the app one audio file and get back several "unmixed" tracks. The algorithm in between can
be replaced without changing anything around it.

```
                       ┌──────────────────────────────┐        song_tracks/
 song.wav ──► read ──► │  ISourceSeparator            │ ──► write ──►  harmonic.wav
                       │  (HPSS, bands, ... = any)    │                percussive.wav
                       └──────────────────────────────┘
        fixed                   replaceable                    fixed
```

| Decided | |
|---|---|
| Input | One audio **file** (WAV first). A microphone recording is saved to a file first, then follows the same path |
| Output | Several audio **files**, always in the same format (§2) |
| Algorithm | Pure DSP, replaceable |
| Machine learning | **Not now.** Nothing below depends on it, and nothing blocks it later |

**What to expect without ML:** DSP splits a sound by its *character* (held notes or hits, low or high, centre
or sides), not by *instrument*. It can separate drums from a sax. It cannot separate a sax from a
guitar playing the same register: both are "harmonic".

---

## 2. The contract: what never changes

Every algorithm must respect these rules. One shared test suite checks them for all algorithms (§6).

| # | Rule | Why |
|---|---|---|
| 1 | At least 2 tracks, in a fixed order, each with a stable id (`harmonic`, `percussive`) | The id becomes the file name and the UI label |
| 2 | Each track has the **same sample rate, channel count and length** as the input | Tracks can be opened together in any audio editor |
| 3 | Tracks are **aligned** with the input: no added delay | Same reason |
| 4 | **The tracks add up to the input** (error below −80 dB relative to the input's peak) | Nothing is lost: playing all tracks gives the original back |
| 5 | Files are 32-bit float WAV, with no normalizing and no clipping | Needed for rule 4. `io::writeWav` already writes this format |
| 6 | Same input and settings give the same output | Tests and comparisons mean something |

**The list of tracks depends on the algorithm.** HPSS gives 2 tracks and a band split gives 3. The format is
fixed, but the ids are declared by the algorithm. A fixed list such as `vocals/drums/bass/other` would be
wrong for DSP methods, which cannot fill it honestly.

**Rule 4 for a future algorithm that does not add up:** it adds one last track, `residual` = input − sum of
the others. The rule then holds for any algorithm.

---

## 3. Architecture

### 3.1 Where it goes

```
Front ends   apps/cli "separate"  ·  later: apps/desktop tab, android/ tool
                  │
File job     separation/  md_separation_file   separateFile(): file → separator → files
                  │              └──────────► io/  readWav, writeWav
Algorithms   separation/  md_separation        ISourceSeparator · MaskSeparator · HPSS, bands
                  │                            (pure: no files, no threads, no UI)
Analysis     dsp/         Fft · Window · MedianFilter · Stft  ← NEW
Core         core/        AudioBuffer
```

- One new module, `separation/`, with **two CMake targets**: the algorithms and the file job. `audio/`
  already does this with `md_audio` and `md_audio_wav`. The algorithms never see a file, so tests run in memory.
- Dependencies still point **down only**.

### 3.2 Why it is not a plugin

`core::IAudioProcessor` changes one block in place, in real time, with one output. Separation needs the
context around each moment, produces several outputs and may allocate memory. It is offline work and gets
its own interface. The real-time rules do not apply, because it never runs on the audio thread.

### 3.3 The interface

```cpp
namespace muffledduck::separation {

struct TrackInfo {
    std::string id;    // "harmonic": stable, used as the file name
    std::string name;  // "Harmonic": shown to people
};

/// Called with 0..1. Returns false to cancel.
using ProgressCallback = std::function<bool(float)>;

class ISourceSeparator {
public:
    virtual ~ISourceSeparator() = default;

    [[nodiscard]] virtual std::vector<TrackInfo> tracks() const = 0;

    /// One buffer per entry of tracks(), in the same order, following the contract.
    /// Empty when cancelled. Offline: may allocate and throw.
    [[nodiscard]] virtual std::vector<core::AudioBuffer> separate(
        const core::AudioBuffer& input, double sampleRate, const ProgressCallback& progress) = 0;
};

}  // namespace muffledduck::separation
```

- **Settings** (window size, band limits) go in each algorithm's constructor, not in the interface.
- A small factory, `makeSeparator("hpss")`, turns a name into an algorithm. It is the **only** place that
  knows the full list, so a new algorithm is one class plus one line.
- `separateFile(inputPath, outputDir, separator, progress)` does the read, separate and write steps. All
  front ends call it, so they all give the same result.

### 3.4 One shared engine: masks

Most DSP methods share the same skeleton. Only the middle step differs:

```
input ──► STFT ──► masks: for each time/frequency cell, ──► apply ──► inverse STFT ──► tracks
                   the share given to each track            to each
                   (shares add up to 1)
```

`MaskSeparator` implements `ISourceSeparator` and does everything except the masks. An `IMaskEstimator`
supplies those. Since the shares add up to 1, **rule 4 holds by construction**.

This is a convenience, not an obligation: an algorithm that does not use masks implements `ISourceSeparator`
directly.

---

## 4. Algorithms

| Algorithm | Tracks | Idea | When |
|---|---|---|---|
| **HPSS** (harmonic/percussive) | `harmonic`, `percussive` | In a spectrogram, held notes are horizontal lines and hits are vertical lines. A median filter along each direction keeps one and removes the other | **First** |
| **Band split** | `low`, `mid`, `high` | Fixed masks by frequency | **Second**: simple, and proves the algorithm can be swapped |
| HPSS with a third track | + `residual` | Sounds that are neither clearly held nor clearly hits (breath, noise) go to their own track | Later |
| Centre / sides | `centre`, `sides` | Compares left and right | Later. **Stereo files only**: useless on a phone's mono recording |
| Repetition (REPET) | `background`, `foreground` | A loop that repeats is the background; what changes is the foreground | Later |

**Change from our discussion:** I had suggested Linkwitz-Riley crossover filters for the band split. They
break rule 4: the bands add up to the right *volume* but with shifted phase, so the sum is not the original
signal. Masks avoid this and reuse the same engine.

### 4.1 HPSS starting settings

| Setting | Value at 48 kHz | Note |
|---|---|---|
| Window | 4096 samples (85 ms), Hann | Scaled with the sample rate, rounded to a power of two |
| Hop | 1024 (a quarter window) | |
| Median over time | 17 frames (about 0.36 s) | Keeps held notes |
| Median over frequency | 31 bins (about 360 Hz) | Keeps hits |
| Mask | H² / (H² + P²), and 1 minus that | Soft mask: fewer artifacts than all-or-nothing |
| Stereo | One mask for both channels | Keeps the stereo image, and halves the median work |

**Quick prototype** (Python, 4 s of synthetic sound, a 220 Hz tone plus noise bursts). SDR measures how
close a track is to the true one; higher is better.

| Mix | Tone SDR, before → after | Hits SDR, before → after |
|---|---|---|
| Held tone + hits | 12.6 → 29.6 dB | −12.6 → 17.0 dB |
| Plucked tone + hits | 5.6 → 20.0 dB | −5.6 → 14.4 dB |

Windows of 2048 and 8192 gave similar results, except that 8192 was 2 dB worse on plucked notes. The tracks
added up to the input to within rounding. Real music overlaps far more, so **expect lower numbers** there.

**Known limits:** the attack of a guitar or piano note goes to `percussive`. A voice ends up in both tracks.

---

## 5. What exists and what is missing

| Need | Status |
|---|---|
| Read WAV (16/24-bit, float), write float WAV | ✅ `io::readWav`, `io::writeWav` |
| FFT and inverse FFT, Hann window | ✅ `dsp::Fft`, `dsp::makeWindow` |
| Median | ⚠️ `dsp::MedianFilter` holds at most 31 values (just enough) and sorts on every read. Its window ends at the newest value, so results must be shifted back by half a window. Measure its speed before replacing it |
| STFT and inverse STFT | ❌ New `dsp::Stft`. Pads both ends so the first and last samples are rebuilt correctly |
| `separation/` module | ❌ New |
| MP3 / FLAC input | ❌ Later. miniaudio, already used on the desktop, can decode both, but decoding is switched off in `MiniaudioConfig.hpp` |

**Memory:** a 3-minute stereo file at 48 kHz takes about 70 MB per copy, so about 210 MB for the input and
two tracks, plus the spectrograms. That is fine on a PC but heavy on a phone. The Android step will need a
length limit or processing in pieces. For pieces, the file job would stream to disk, which **would change
the interface** in §3.3; the file contract in §2 would stay the same.

---

## 6. Tests

1. **Contract suite, run on every algorithm** (GoogleTest parameterized tests): rules 1–4 and 6, on mono,
   stereo, silence, a file shorter than one window, an empty file, and 44.1 and 48 kHz. A new algorithm
   joins by adding one line.
2. **`Stft`**: forward then inverse gives the input back, including both ends.
3. **Quality**: mix two known signals from `SignalGenerator`, separate, and compare with the originals.
   First threshold: each track gains at least 10 dB of SDR (the prototype gained 14 to 30 dB).
4. **File job**: file names, format, and the sum of the written files.
5. **By ear**: a few real recordings. No number replaces this.

---

## 7. Steps

Each step is one branch and one PR.

| Step | Content | Done when |
|---|---|---|
| **1** | `dsp::Stft` | The round trip is exact to −80 dB |
| **2** | `separation/`: interface, `MaskSeparator`, HPSS, contract suite | Contract and quality tests pass |
| **3** | File job + `muffledduck-cli separate song.wav --method hpss --out song_tracks/` | **You can listen to the tracks of your own files** |
| **4** | Band split | It is added without touching the file job, or the CLI beyond its help text |
| **5** | Listen, then decide: improve HPSS, add an algorithm, or move on to a UI | |
| Later | Desktop tab (open, progress, mute/solo per track), then Android (record or pick a file) | |

Steps 1–4 change nothing visible on the phone, but merging to `main` still publishes an APK.

**CLI rules:** an existing track file is not overwritten unless `--force` is given. An unknown method lists
the valid ones.

---

## 8. Open questions

1. **Track list:** is it fine that each algorithm declares its own tracks (§2), or do you want the same track
   names whatever the algorithm? *Proposed: declared by the algorithm.*
2. **First real use:** which sounds do you want to split? Drums against the rest suits HPSS. Sax out of a
   band does not, and would bring ML back on the table.
3. **Input formats:** is WAV enough to start, or do you need MP3 from day one? *Proposed: WAV.*
4. **First UI after the CLI:** desktop or phone? *Proposed: desktop, for the memory reasons in §5.*
