# 0004: A C++ thread writes the take to disk, fed by the one microphone stream

- **Status:** Accepted (Product Owner, 2026-12-22)
- **Date:** 2026-12-22
- **Feature:** 001-record-audio
- **Design doc:** [001-record-audio](../design/001-record-audio.md)

From the microphone to the file. [ADR 0005](0005-recording-in-the-app.md) covers the app, the answers to T1 to T9 and the
task split for both.

## Context

- One Oboe stream feeds `AnalysisEngine` through `TunerService`. It already survives rotation and tab changes.
- The audio thread may only copy and count: no lock, I/O, allocation or blocking call.
- Takes last a few minutes, 30 at most (260 MB). A kill or an empty battery may cost 5 seconds at most.
- `io::readWav` reads 24-bit files. `io::writeWav` writes only 32-bit float, from memory.

## Options

**Getting the samples to the file**

| Option | For | Against |
|---|---|---|
| **Second ring buffer and a writer thread, on the same stream** | Analysis and disk cannot delay each other; `SpscRingBuffer` exists | One more thread during a take |
| The analysis thread writes the file | No new thread | A slow disk stops the tuner, and a slow analysis loses sound |
| Keep the take in memory, write it on **Stop** | Simplest | A kill loses the take (AC4, AC14) |
| A second stream, `MediaRecorder` or `AudioRecord` | Ready made | Two captures of the same microphone in one app, which we cannot assume works on every phone |

**Surviving a kill**

| Option | For | Against |
|---|---|---|
| **Update the header after every write** | The file is a complete WAV at all times: no repair, no "finish" step | One seek and 44 bytes, twice a second |
| Real sizes only at the end, repair at the next start | Append only | A repair function, its JNI, and cases where it fails |

**Sample format:** 24-bit PCM, 8.64 MB per minute. 16-bit adds rounding noise that is audible after raising a quiet take a lot;
32-bit float is larger, opens in fewer apps, and brings nothing audible.

## Decision

```
Oboe callback ─► SplitSink ─┬─► AnalysisEngine  (unchanged)
                            └─► TakeRecorder.onAudio: peak, copy into its ring (2^18 floats, 1 MB, 5.5 s)
                                       ▼
                            writer thread, every 500 ms: empty the ring, append to the file, sync
```

- **Audio thread:** computes the block's peak, and copies into the ring while a take is active. It never wakes the writer, so
  the callback makes no system call.
- **Writer thread:** exists only during a take. It waits 500 ms on a condition variable, which only `finish()` notifies.
- **Full ring:** the take ends as a write failure, with everything before that point in the file. Sound is never skipped (AC17).
- **A take ends by itself** when `prepare()` is called during it (the stream reopened on another microphone), when no audio came for
  2 s, at the time limit, or when a write fails. The stream keeps running for the meter and the tuner.
- **Conversion:** `round(x * 8388608)`, clamped to 24 bits: the inverse of `readWav`. No gain, no dither.
- `TakeRecorder` lives in `engine/`, beside `AnalysisEngine`, which has the same shape and the ring. No new library.

Measured with a throwaway prototype on the development container (**not a phone**): the slowest append with its sync took 3.4 ms;
30 minutes of audio were written in 1 s; the largest error after `readWav` was -144.5 dBFS; a process killed with `SIGKILL`
left a file with every completed append, read by `readWav` and `ffprobe`.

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

It replaces the default constructor. A member `audio::SplitSink m_sink{m_engine, tap}` is what `start()` gives to the source. The CLI
and the desktop app do not change.

### `io/`: `WavAppender.hpp`, and one function in `WavFile.hpp`

```cpp
/// A mono 24-bit PCM WAV file that grows, and is complete and readable after every append().
/// Not real-time: it blocks on the disk. One thread at a time.
class WavAppender {
public:
    /// Creates or replaces the file, with no sound in it. Throws WavError.
    WavAppender(const std::filesystem::path& path, std::uint32_t sampleRate);

    /// Writes the samples, then the header, then syncs, so that they also survive a power loss.
    /// Throws WavError, also above 2 GB; the file then still holds the previous appends.
    void append(std::span<const float> mono);
    /// Frames of the appends that succeeded.
    [[nodiscard]] std::uint64_t numFrames() const noexcept;
};
```

It is move-only through its members: `std::unique_ptr<std::FILE, ...>` closes the file. Buffering is off (`setvbuf`). Each append seeks to
`44 + 3 * numFrames()`, so it also overwrites the pad byte that RIFF asks for after an odd data size. Sync is `fsync(fileno(f))`,
or `_commit(_fileno(f))` on Windows.

```cpp
/// Length in seconds, from the chunk headers only. Throws WavError if it is not a WAV file that readWav() can read.
[[nodiscard]] double readWavDuration(const std::filesystem::path& path);
```

### `engine/`: `TakeRecorder.hpp`

```cpp
/// Why a take ended. The app only needs "Stopped or not"; the rest is for the log and the tests.
enum class TakeEnd { None, Stopped, InputChanged, NoInput, TimeLimit, WriteFailed };

struct TakeLimits {  // parameters, so that tests reach them in milliseconds
    double maxSeconds = 1800.0;
    double inputTimeoutSeconds = 2.0;
};

struct TakeResult {
    TakeEnd end = TakeEnd::None;   ///< None: there was no take.
    std::uint64_t numFrames = 0;   ///< In the file.
};

class TakeRecorder final : public audio::IAudioSink {
public:
    static constexpr std::size_t kRingCapacity = std::size_t{1} << 18;
    static constexpr std::chrono::milliseconds kWritePeriod{500};

    TakeRecorder();
    ~TakeRecorder() override;  ///< Finishes an active take.
    TakeRecorder(const TakeRecorder&) = delete;
    TakeRecorder& operator=(const TakeRecorder&) = delete;

    // ---- IAudioSink ----
    void prepare(double sampleRate) override;                      ///< During a take: ends it, InputChanged.
    void onAudio(std::span<const float> mono) noexcept override;   ///< Audio thread.

    // ---- control thread (may block on the disk) ----
    /// Creates the file and starts the writer thread. False if the file could not be created, no input
    /// was prepared, or the previous take was not collected with finish().
    bool start(const std::filesystem::path& path, const TakeLimits& limits = {});
    /// Stops if still active, writes what is left, joins the thread. If that last write fails, end is WriteFailed.
    TakeResult finish();

    // ---- any thread, never blocks ----
    /// Sound is being kept. False before start(), and as soon as the take ends for any reason.
    [[nodiscard]] bool isActive() const noexcept;
    /// Length of the current or last take, counting what still waits in the ring.
    [[nodiscard]] double seconds() const noexcept;
    /// Largest |sample| since the last call (one reader thread). Works between takes too.
    float takePeak() noexcept;
};
```

Rules for the implementation:

- One mutex covers `start`, `finish` and `prepare`. The audio and writer threads never take it. `prepare()` runs on Oboe's error
  thread, not on the audio thread, so it may wait.
- The first end reason wins (`compare_exchange` from `None`).
- `start()` empties the ring by popping, not with `clear()`: the audio thread may be running.
- The writer thread catches `WavError`. No exception leaves the class.
- `md_engine` links `muffledduck::io` as `PRIVATE`, and the first comment of `io/CMakeLists.txt` ("so the Android engine does not
  pull it in") must change. `affected.py` follows the link by itself.

## Tests

On the PC, in `md_tests_io` and `md_tests_engine`.

| What | Proof |
|---|---|
| Round trip (AC5) | 440 Hz at 0.5: `readWav` gives the same rate and length, 1 channel, largest error under -138 dBFS |
| Exact values | Every multiple of 1/32768 in [-1, 1) comes back equal. +1.5 and -1.5 come back as 8388607/8388608 and -1 |
| Complete at all times (AC4, AC14) | Appends of 0, 1, 2, 3 and 4,801 frames: after each, the file is read back whole, and its size is 44 + data + pad |
| Duration | Equals the frames written; stereo and 16-bit files too. Text, empty and zero-filled files throw |
| Continuity (AC6) | A ramp pushed by a second thread in blocks of 1 to 1,000 samples: the same ramp in the file |
| Peak (AC20) | 1 kHz sine at -20 dBFS: within 0.1 dB. A second call without audio returns 0 |
| Time limit (AC15) | `maxSeconds = 0.5`: `TimeLimit`, exactly 24,000 frames |
| Full ring (AC17) | One push of 2 x `kRingCapacity`: `WriteFailed`, and the file holds the first `kRingCapacity` samples |
| Failed write (AC17) | Linux: `RLIMIT_FSIZE` of 100 kB, `SIGXFSZ` ignored: `WriteFailed`, file readable |
| Input changed or lost (AC13) | `prepare(44100)` during a take: `InputChanged`, file still at 48 kHz. No audio with a 0.2 s timeout: `NoInput` |
| Split | Both sinks get the same blocks; a null second sink works |

## Parts that can be built in parallel

Parts 1 (`io`) and 2 (`audio`, `engine`) of [ADR 0005](0005-recording-in-the-app.md#parts-that-can-be-built-in-parallel).

## Consequences

- A kill costs up to about 0.5 s, and a power loss about the same plus the sync.
- The PC app will record with the same class: only the source differs.
- **Assumptions:** a phone never blocks the disk for 5 s; `fsync` on a new file also saves its directory entry.
- Sound that Android loses before our callback is not seen.
