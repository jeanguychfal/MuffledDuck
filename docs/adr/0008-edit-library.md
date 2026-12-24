# 0008: Edits are layers over the original file, in a small `edit/` library; nothing is loaded in memory

- **Status:** Accepted by the PM, PO review at delivery
- **Date:** 2026-12-23
- **Feature:** 003-waveform-editing
- **Design doc:** [003-waveform-editing](../design/003-waveform-editing.md)
- **Partly replaced by [0012](0012-tracks-as-data.md#what-changes-in-earlier-adrs):** `EditHost` is gone and no file stays open. What each edit computes, the layers and the peaks are still right

The C++ side. [ADR 0009](0009-editor-in-the-app.md) covers playback, saving, the screens, and holds the task list.

## Context

- Trim, cut, fade in, fade out, and an undo without a fixed number of steps that gives back the original sample for sample.
- Samples that no edit touched stay identical in 24-bit. What is heard is what is saved.
- Takes last a couple of minutes. 30 minutes must work: 345 MB as floats, and `readWav` also holds the 259 MB of the file while it decodes.
- `writeWav` writes 32-bit float. `WavAppender` writes 24-bit mono, but syncs the disk at every append.
- Mix, unmix and autotune come later and will also read stored sound.

## Options

| Question | Chosen | Rejected |
|---|---|---|
| How an edit is kept | **A layer that reads the sound below it and changes what it returns** (Decorator). Undo removes the top layer, so it is exact and costs no memory | Changing a float buffer in place: 345 MB, and undo needs copies. A new file per edit: up to 259 MB written per tap |
| | | A list of pieces with gain curves: one object must combine joints and fades that overlap. With layers, each edit is about 20 lines tested alone |
| Where samples live | **Read from the open file, in blocks** | In memory: see above |
| What the waveform is drawn from | **The loudest sample of every 64, worked out again after each edit** from the edited sound | Several levels of detail: not needed, see the measurements. Combining the peaks of the original with the gains: a second, approximate version of each edit |
| Where the interface goes | **`core::ISampleSource`**: `io` implements it, `edit` uses it, neither knows the other | In `edit/`: `io` or mix would depend on the editor |

**Measured** in the cloud container (4 cores, `-O2`, 48 kHz, prototype of the design below, one run each). The phone was not measured.

| | 2 minutes | 30 minutes |
|---|---|---|
| Open the file and compute the peaks | 23 ms | 346 ms |
| One cut, with the new peaks | 20 ms | 352 ms |
| Peaks through 10 edits / through 1010 edits | 40 / 25 ms | 411 / 458 ms |
| Write the 24-bit file, one sync every 10 s of sound | 48 ms | 827 ms |
| Largest of 64-sample peaks for 1000 columns, whole recording | 0.12 ms | 3.7 ms |
| Peak memory of the process | 9 MB | 17 MB |

The 1010 edits include 1000 cuts at one place, the worst case for nested joints: the cost does not explode.
**Assumption:** the PO's phone is at most 10 times slower. Then 2 minutes open in 0.25 s and are written in 0.5 s, within the limits of 1 s (AC3, AC22, AC24).

## Decision

```
core/     ISampleSource: a stored mono sound, read anywhere
io/       WavReader (new): implements it on a file, in blocks.  WavAppender: can sync once instead of at every append
edit/     (new, depends on core only) the four edits, the history, the peaks. No file, no thread, no UI
bridge/   EditHost (new): opens the file, limits, writes the result.  jni/EditJni.cpp, jni/JniSupport.hpp
```

Not real-time code: it blocks on the disk and allocates. All of it runs on the `audio-control` thread, never on the audio thread.

### What each edit computes

`in` is the sound before the edit, `N` its length, `[a, b)` the selection in frames, `h = round(0.005 × rate)` (240 at 48 kHz).

| Edit | Length | Result |
|---|---|---|
| Trim | `b - a` | `in(a + n)`. If `a > 0`, the first `h` samples are multiplied by `n / h`. If `b < N`, the last `h` by the mirror of it. No fade at an end that was already the recording's |
| Cut, `a > 0` and `b < N` | `N - (b - a)` | Before `a - k`: `in(n)`. From `a + k`: `in(n + b - a)`. Between: `(1 - w) in(n) + w in(n + b - a)`, `w = (n - (a - k) + 0.5) / 2k`, `k = min(h, a, N - b)`. The blend uses the removed sound, so the length is exact |
| Cut, `a = 0` or `b = N` | same | What is left, with the 5 ms fade of Trim at the new start or end |
| Fade in | `N` | Gain `g = x²`, `x = (n - a) / (b - a - 1)`. If `a > 0`, the first `h` samples use `g + (1 - g)(1 - i / h)`, `i = n - a`: from full level down to the curve |
| Fade out | `N` | The mirror: `x` from 1 to 0, joined at its end if `b < N` |

- Outside these zones a layer passes samples on without any arithmetic. 24-bit to float and back is exact, so they are saved bit for bit.
- **Limit:** each layer adds a level of calls. 1000 edits are tested; the stack would end after several thousand, which nobody taps.

## API

```cpp
namespace muffledduck::core {
/// A stored mono sound that can be read anywhere, in any order. Not real-time: read() may block and throw. One thread at a time.
class ISampleSource {
public:
    virtual ~ISampleSource() = default;
    [[nodiscard]] virtual std::uint64_t numFrames() const noexcept = 0;
    /// Fills `out` with the frames from `first` on. first + out.size() must be <= numFrames().
    virtual void read(std::uint64_t first, std::span<float> out) = 0;
};
}

namespace muffledduck::io {
/// A mono WAV file of any format of readWav(), read in blocks. Keeps the file open. The decoding and the parsing of the chunks are those of WavFile.cpp, shared.
class WavReader final : public core::ISampleSource {
public:
    explicit WavReader(const std::filesystem::path& path);   ///< Throws WavError: not such a file, or not mono.
    [[nodiscard]] std::uint32_t sampleRate() const noexcept;
    [[nodiscard]] std::uint64_t numFrames() const noexcept override;
    void read(std::uint64_t first, std::span<float> out) override;   ///< Throws WavError.
};

class WavAppender {   // added
public:
    enum class Sync { EveryAppend, OnRequest };
    WavAppender(const std::filesystem::path& path, std::uint32_t sampleRate, Sync sync = Sync::EveryAppend);
    void sync();      ///< Now public. Throws WavError.
};
}

namespace muffledduck::edit {
struct FrameRange { std::uint64_t first = 0; std::uint64_t end = 0; };   ///< Without `end`.
enum class EditKind { Trim, Cut, FadeIn, FadeOut };

/// A sound and its edits, the last one on top. One thread at a time.
class EditSession {
public:
    EditSession(std::unique_ptr<core::ISampleSource> original, double sampleRate);   ///< Owns it.
    [[nodiscard]] std::uint64_t minFrames() const noexcept;       ///< 0.05 s, rounded to the nearest frame.
    /// False, and nothing changes: outside the sound, shorter than minFrames(), Trim of everything, Cut that leaves less than minFrames().
    bool apply(EditKind kind, FrameRange range);
    bool undo() noexcept;                                         ///< False: nothing to undo.
    [[nodiscard]] std::size_t numEdits() const noexcept;
    /// The sound after the first `edits` edits. Valid until one of them is undone. Throws std::out_of_range.
    [[nodiscard]] core::ISampleSource& soundAfter(std::size_t edits);
    [[nodiscard]] core::ISampleSource& sound() noexcept;          ///< After all of them.
};

/// The largest |sample| of each group of framesPerPeak; the last group may be shorter. Throws what read() throws.
[[nodiscard]] std::vector<float> peaksOf(core::ISampleSource& sound, std::size_t framesPerPeak);
}

namespace muffledduck::bridge {
/// One opened recording. audio-control thread only.
class EditHost {
public:
    static constexpr double kMaxSeconds = 1860.0;
    static constexpr std::size_t kFramesPerPeak = 64;
    /// Throws: WavReader's errors, no sound, over 31 minutes, a rate outside 8000 to 192000 Hz.
    explicit EditHost(const std::filesystem::path& file);
    [[nodiscard]] std::uint32_t sampleRate() const noexcept;
    [[nodiscard]] std::uint64_t numFrames() const noexcept;       ///< Of the edited sound.
    [[nodiscard]] std::uint64_t minFrames() const noexcept;
    [[nodiscard]] std::vector<float> peaks();
    /// The new peaks. Empty: refused. If it throws, nothing has changed: undo() computes the peaks before it removes the layer.
    [[nodiscard]] std::vector<float> apply(edit::EditKind kind, edit::FrameRange range);
    [[nodiscard]] std::vector<float> undo();
    /// Writes a part of the edited sound as a 24-bit mono WAV, in blocks of 10 s. durable: synced at the end.
    /// Throws WavError; the caller deletes what was written.
    void write(edit::FrameRange range, const std::filesystem::path& file, bool durable);
};
}
```

- The layer classes (`TrimLayer`, `CutLayer`, `FadeLayer`) are private, in `edit/src/`. A new edit is a new layer and a new `EditKind`.
- `EditJni.cpp` is compiled into both JNI libraries, like `JniBridge.cpp`, and holds no logic. `pathFromUtf8` and `orFallback`, today copied in
  `JniBridge.cpp` and `PcJni.cpp`, move to `JniSupport.hpp`. Errors are logged there, without a path.
- The file stays open while the editor is. On Windows it can then not be deleted or renamed from outside; on the phone nobody else can reach it.
- 16-bit files are also kept bit for bit. A 32-bit float file is rounded to 24-bit and limited to full scale.

## Tests

| Library | What proves it |
|---|---|
| `io` | `WavReader` against `readWav` on 16-bit, 24-bit and float files: identical, for blocks of 1, 1000 and 65536 frames, at the start, middle and end, with an extra chunk before the data. Stereo, empty, and cut before the samples: `WavError`. Cut inside the samples: what is there is read, like `readWav`. All 2^24 values of a 24-bit sample come back identical through `WavReader` and `WavAppender`. `OnRequest`: same bytes as `EveryAppend` |
| `edit`, trim and cut | Exact lengths. All samples identical (`==`) outside the zones of the table. No fade at an end that was the recording's. Cut at the start, at the end, and 1 ms after the start (`k` shorter). 440 Hz at full level cut at 200 positions: no step above 2 times the tone's largest step (prototype, one position: 1.01 times) |
| `edit`, fades | Constant 1.0: gain 0 at the silent end, 0.25 ± 0.01 halfway, 1 at the other end; nothing outside changes; in the middle of a recording, no step above 1/h + 0.01 within the 5 ms join |
| `edit`, history | Ten mixed edits, ten undos: identical at each step. 1000 cuts at one place: the peaks of 2 minutes in under 2 s. Reading in blocks of 1, 77 and 65536 frames gives the same samples through 10 edits. Each refusal changes nothing |
| `edit`, peaks and length | One loud sample is in exactly one peak. A made-up source of 86.4 million frames (30 minutes, not stored): cut near the end, peaks right, no allocation in proportion to the length but the peaks |
| `bridge` | A 24-bit file: open, cut, write, read again: identical outside the blend. The original keeps its bytes. A part written alone equals the same part of the whole. Refused: stereo, no sound, damaged, 31 min 1 s at 8 kHz. A folder that does not exist: throws. A source that starts to fail: `apply` and `undo` throw and change nothing. A name with accents and an emoji. No path in the log |

At 44.1 kHz `h` is 221 frames: trim and cut are also tested there.

## Parts that can be built in parallel

See the tasks of [ADR 0009](0009-editor-in-the-app.md#tasks): `core` and `io` first, then `edit`, then `bridge`. The Kotlin logic does not wait for them.

## Consequences

- Playback and saving use the same `write`, so they cannot differ.
- Mix, unmix and autotune can read recordings through `ISampleSource` and need nothing of `edit/`.
- An edit, an undo and a save take time in proportion to the recording: unnoticeable at 2 minutes, perhaps several seconds on a phone at 30.
- Mono only. Stereo later means another interface or two sources: not decided here.
