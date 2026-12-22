# 0004: A C++ thread writes the take to disk, fed by the one microphone stream

- **Status:** Proposed
- **Date:** 2026-12-22
- **Feature:** 001-record-audio
- **Design doc:** [001-record-audio](../design/001-record-audio.md)

This ADR covers the path from the microphone to the file. [ADR 0005](0005-recording-in-the-app.md) covers the
app: interruptions, playback, the list, the screen, the answers to T1 to T9 and the task split for both.

## Context

- One Oboe stream feeds `AnalysisEngine` through `TunerService`. It already survives rotation and tab changes.
- The audio thread may only copy and count: no lock, I/O, allocation or system call that can block.
- A take lasts hours, so memory must stay constant. A kill or an empty battery may cost 5 seconds at most.
- `io::writeWav` writes from memory. `io::readWav` reads 16-bit, 24-bit and 32-bit float.

## Options

**Getting the samples to the file**

| Option | For | Against |
|---|---|---|
| **Second ring buffer and a writer thread, on the same stream** | One stream; analysis and disk cannot delay each other; `SpscRingBuffer` exists | 2 MB more memory |
| The analysis thread writes the file | No new thread | A slow disk stops the tuner, and a slow analysis loses sound |
| A second Oboe stream for recording | Independent | Two captures of the same microphone in one app, which we cannot assume works on every phone |
| Android `MediaRecorder` or `AudioRecord` in Kotlin | Ready made | Needs the microphone for itself; `MediaRecorder` has no WAV output; not reusable on the PC |

**Where the class lives:** in `engine/`, beside `AnalysisEngine`, which has the same shape (an `IAudioSink` with a ring
and a thread). A new library would only hold this one class and would still depend on `engine` for the ring.

**Sample format**

| Option | 48 kHz mono | Against |
|---|---|---|
| **24-bit PCM** | 8.64 MB per minute | 3 bytes per sample to pack |
| 16-bit PCM | 5.76 MB per minute | Rounding noise near -98 dBFS: audible after raising a quiet take a lot |
| 32-bit float | 11.5 MB per minute | Fewer apps open it; no audible benefit: 24 bits already reach -144 dBFS |

**Keeping the file readable after a crash**

| Option | For | Against |
|---|---|---|
| **Placeholder sizes, real ones at the end, repair at the next start** | The file is only appended to; the repair needs just the file length | The repair must run before the list is read |
| Rewrite the header every few seconds | The file is always exact | Seeks in the middle of a take, for a file nobody else can open meanwhile: it is private and still has its temporary name |
| Raw samples, converted when the take stops | Trivial writer | A 1-hour take would need seconds of copying, and twice the space |

## Decision

```
Oboe callback ─► SplitSink ─┬─► AnalysisEngine  (unchanged)
                            └─► TakeRecorder.onAudio: peak, zero count, copy into its ring
                                       ring: 2^19 floats, 2 MB, 10.9 s at 48 kHz
                                       ▼
                            writer thread, every 100 ms: drain, encode, append; sync every 2 s
```

- **Audio thread:** computes the block's peak, counts trailing digital zeros, and copies into the ring while a take is
  active. It does **not** wake the writer: the writer polls, so no system call is added to the callback.
- **Writer thread:** exists only during a take. It waits on a condition variable for 100 ms (only the control thread
  notifies it), then writes everything in the ring. Every 2 s it calls `fsync` and checks the free space.
- **Lost samples:** if the ring is full, the samples that do not fit are dropped and counted. Nothing is inserted in their
  place. The ring absorbs a disk stall of 10.9 s.
- **File:** plain 44-byte header, PCM tag 1, 24-bit, mono, at the rate given by `prepare()` (Oboe converts to 48 kHz). The
  sizes are `0xFFFFFFFF` until `finish()`. An odd data size gets the pad byte that RIFF requires.
- **Conversion:** `round(x * 8388608)`, clamped to the 24-bit range. This is the inverse of `readWav`, so a sample that came
  from 16-bit or 24-bit hardware keeps its exact value. No gain, no dither.
- **A take ends by itself** when: `prepare()` is called during it (the stream was reopened on another device), no audio
  came for 2 s, the maximum length is reached, space is low, or a write fails. The file is then already complete;
  `finish()` returns the reason. The stream itself keeps running for the meter and the tuner.

Measured with a throwaway prototype on the development container (a PC-class CPU and disk, **not a phone**): 1 hour of
audio encodes and writes in 0.56 s; at real-time pace the ring never held more than 5,568 of its 524,288 samples; the
slowest `fsync` took 17 ms; `finish()` took under 1 ms; the largest error after `readWav` was -144.5 dBFS; a take
killed with `SIGKILL` was fully readable; a 6-hour file (3.11 GB) was repaired in under 1 ms.

## API

### `audio/`: `SplitSink.hpp` (header only)

```cpp
/// Sends one source to two sinks, in order. Does not own them; both must outlive the source.
class SplitSink final : public IAudioSink {
public:
    explicit SplitSink(IAudioSink& first, IAudioSink* second = nullptr) noexcept;
    void prepare(double sampleRate) override;                      // calls both
    void onAudio(std::span<const float> mono) noexcept override;   // real-time
};
```

### `engine/`: `TunerService.hpp` (changed)

```cpp
/// tap: an optional second receiver of the same audio. Not owned; must outlive the service.
explicit TunerService(audio::IAudioSink* tap = nullptr);
```

It replaces the default constructor. The service gets a member `audio::SplitSink m_sink{m_engine, tap}`, and `start()`
passes `m_sink` to the source. The CLI and the desktop app do not change.

### `io/`: `WavStreamWriter.hpp`, `WavInfo.hpp`

```cpp
/// Appends mono audio to a 24-bit PCM WAV file. One thread at a time; not real-time (blocks on the disk).
class WavStreamWriter {
public:
    /// Longest file: the RIFF size field is 32 bits (8.2 h at 48 kHz).
    static constexpr std::uint64_t kMaxFrames = (0xFFFFFFFFULL - 37U) / 3U;

    /// Creates or replaces the file and writes the header with unknown sizes. Throws WavError.
    WavStreamWriter(const std::filesystem::path& path, std::uint32_t sampleRate);
    /// Closes without completing the header: the file is left as after a crash, for repairWav().
    ~WavStreamWriter();
    WavStreamWriter(const WavStreamWriter&) = delete;
    WavStreamWriter& operator=(const WavStreamWriter&) = delete;

    /// Appends. Throws WavError if not everything was written; framesWritten() then counts the whole
    /// frames that are in the file, and finish() may still be called.
    void write(std::span<const float> mono);
    /// Makes what was written survive a power loss. Throws WavError.
    void sync();
    /// Writes the pad byte and the real sizes, syncs and closes. Call once. Throws WavError.
    void finish();
    [[nodiscard]] std::uint64_t framesWritten() const noexcept;
};
```

```cpp
struct WavInfo {
    double sampleRate = 0.0;
    std::uint16_t channels = 0;
    std::uint16_t bitsPerSample = 0;
    std::uint64_t numFrames = 0;  ///< Never more than the file really holds.
};
/// Reads the chunk headers only, never the samples. Throws WavError.
[[nodiscard]] WavInfo readWavInfo(const std::filesystem::path& path);

/// Completes a file that WavStreamWriter left unfinished, from its length. Returns its frames (0 = no sound).
/// Harmless on a complete file. A file shorter than the header counts as no sound. Throws WavError if the
/// header is not WavStreamWriter's (e.g. zeroed by a power loss) or if the file cannot be opened or written.
std::uint64_t repairWav(const std::filesystem::path& path);
```

Implementation notes: use `std::FILE*` with buffering off (`setvbuf`), so that after a failed write the file length says
what was saved. Sync is `fsync(fileno(f))`, or `_commit(_fileno(f))` on Windows. Use 64-bit seeks (`_fseeki64` on
Windows, `fseeko` elsewhere). The header layout and the little-endian helpers go in a private `io/src/WavFormat.hpp`
shared with `WavFile.cpp`.

### `engine/`: `TakeRecorder.hpp`

```cpp
enum class TakeEnd { None, Stopped, InputChanged, InputLost, LimitReached, LowSpace, WriteFailed };

/// Every limit is a parameter, so tests can reach it in seconds.
struct TakeLimits {
    /// Default pending the Product Owner: 4 h (proposed) or 6 h. The app always passes its own value.
    double maxSeconds = 4.0 * 3600.0;            ///< Also capped by WavStreamWriter::kMaxFrames.
    std::uint64_t minFreeBytes = 50'000'000;
    double inputTimeoutSeconds = 2.0;            ///< No audio for this long ends the take (InputLost).
};

struct TakeStatus {
    bool active = false;                ///< Audio is going into the file.
    TakeEnd end = TakeEnd::None;        ///< Why the take ended; None while active or before any take.
    std::uint64_t numFrames = 0;        ///< Kept so far, including what still waits in the ring.
    std::uint64_t lostFrames = 0;
    std::uint64_t zeroTailFrames = 0;   ///< Digital zeros at the end of the input, also between takes. prepare() resets it.
    double sampleRate = 0.0;
};

struct TakeResult {
    TakeEnd end = TakeEnd::None;
    std::uint64_t numFrames = 0;        ///< In the file.
    std::uint64_t lostFrames = 0;
    double sampleRate = 0.0;
    bool fileComplete = false;          ///< False: the header could not be written; use io::repairWav().
};

class TakeRecorder final : public audio::IAudioSink {
public:
    static constexpr std::size_t kRingCapacity = std::size_t{1} << 19;
    static constexpr std::chrono::milliseconds kWritePeriod{100};
    static constexpr std::chrono::milliseconds kSyncPeriod{2000};

    TakeRecorder();
    ~TakeRecorder() override;  ///< Finishes an active take.
    TakeRecorder(const TakeRecorder&) = delete;
    TakeRecorder& operator=(const TakeRecorder&) = delete;

    // ---- IAudioSink ----
    void prepare(double sampleRate) override;                      ///< During a take: ends it, InputChanged.
    void onAudio(std::span<const float> mono) noexcept override;   ///< Audio thread.

    // ---- control thread (may block on the disk) ----
    /// Creates the file and starts the writer thread. False, with lastError(), if the file could not be
    /// created, no input was prepared, or the previous take was not collected with finish().
    bool start(const std::filesystem::path& path, const TakeLimits& limits = {});
    /// Stops if still active, writes what is left, completes the file, joins the thread. Without a take
    /// it returns a default TakeResult.
    TakeResult finish();
    [[nodiscard]] std::string lastError() const;

    // ---- any thread, never blocks ----
    [[nodiscard]] TakeStatus status() const noexcept;
    /// Largest |sample| since the last call (one reader thread). Works between takes too.
    float takePeak() noexcept;
};
```

Rules for the implementation:

- One mutex covers `start`, `finish`, `prepare` and `lastError`. The audio thread and the writer thread never take it.
  `prepare()` runs on Oboe's error thread, not on the audio thread, so it may wait.
- The first end reason wins (`compare_exchange` from `None`).
- `start()` empties the ring by popping, not with `clear()`: the audio thread may be running.
- The writer thread catches `WavError` and `std::filesystem::filesystem_error`. No exception leaves the class.
- `md_engine` links `muffledduck::io` as `PRIVATE`. The comment at the top of `io/CMakeLists.txt` ("so the Android engine
  does not pull it in") is no longer true and must be changed.
- `affected.py` needs no change: it reads the new link by itself, and there is no new library.

## Tests

All on the PC, in `md_tests_io` and `md_tests_engine`. The two new test files are added to `tests/CMakeLists.txt`.

| What | Proof |
|---|---|
| Round trip | 440 Hz at 0.5: `readWav` returns the same rate and length, 1 channel, largest error under -138 dBFS |
| Exact values | Every multiple of 1/32768 in [-1, 1) comes back equal. +1.5 and -1.5 come back as 8388607/8388608 and -1 |
| Odd length | 1, 2 and 3 frames: file size is 44 + data + pad, and `readWav` gives the length |
| Crash | Destroy the writer without `finish()`, cut the file at each of 0 to 50 bytes and at a non-whole frame: `repairWav` never crashes and gives the number of whole frames |
| 6 hours, the longer of the two limits considered | Sparse file of 3.11 GB (Linux only): `repairWav` and `readWavInfo` give 1,036,800,000 frames |
| Bad files | Text, empty and header-only files: `readWavInfo` throws or returns 0 frames. 1,000 zero bytes: `repairWav` and `readWavInfo` throw. Sizes still unknown but header intact: `readWavInfo` gives the length |
| Continuity (AC6) | A ramp pushed by a second thread in blocks of 1 to 1,000 samples: the file holds the same ramp, no gap or repeat |
| Peak (AC20) | 1 kHz sine at -20 dBFS: `takePeak()` within 0.1 dB. A second call without audio returns 0 |
| Lost samples (AC19) | Push 2 x `kRingCapacity` in one call: frames in the file + `lostFrames` = pushed |
| Limit (AC15) | `maxSeconds = 0.5`: `LimitReached`, exactly 24,000 frames |
| Low space (AC17) | `minFreeBytes` at the largest value: `LowSpace`, file readable |
| Write failure (AC17) | Linux: `RLIMIT_FSIZE` of 100 kB with `SIGXFSZ` ignored: `WriteFailed`, file readable |
| Input changed or lost (AC13) | `prepare(44100)` during a take: `InputChanged`, file still marked 48 kHz. No `onAudio` with a 0.2 s timeout: `InputLost` |
| Kill (AC14) | Copy the file during a take fed at real-time pace: the repaired copy misses less than 0.5 s |
| Zero tail (AC12, AC40) | 1 s of zeros: 48,000. One non-zero block, or `prepare()`: 0 |
| Split | Both sinks get the same blocks; a null second sink works |

## Parts that can be built in parallel

See [ADR 0005](0005-recording-in-the-app.md#parts-that-can-be-built-in-parallel). From this ADR: part 1 (`io`) and part 2 (`audio`, `engine`).

## Consequences

- The PC app will record with the same class: only the source differs.
- The file has the rate and format that later editing tools can use directly.
- `engine` now depends on `io`, so a change in `io` also runs the engine tests (it already did).
- **Assumptions:** a phone's `fsync` stays well under 10.9 s; `fsync` on a new file also saves its directory entry on Android's
  file systems. The first is checked on the phone from the log, the second by the battery test, if done.
- Not counted: sound lost by Android before it reaches our callback. See the [design review](0005-recording-in-the-app.md#design-review) in ADR 0005.
