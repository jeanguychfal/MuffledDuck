# 0007: The PC app reuses the phone's native bridge with miniaudio, and small Windows adapters

- **Status:** Accepted for development by the Production Manager, 2026-12-23. The Product Owner asked not to be asked and reviews it with the finished feature
- **Date:** 2026-12-23
- **Feature:** 002-pc-shared-screens
- **Design doc:** [002-pc-shared-screens](../design/002-pc-shared-screens.md)

The sound and Windows side. [ADR 0006](0006-pc-app-build-and-shared-ui.md) covers the build, and holds the task list.

## Context

- `TunerHost` and `JniBridge.cpp` depend on Android in two places only: `OboeInputSource` and `__android_log_print`.
- `MiniaudioCaptureSource` exists. There is no playback in C++ outside Oboe.
- Paths cross JNI as UTF-8, but `pathFromUtf8` builds a `path` from a `std::string`: on Windows that breaks accents.

## Options

| Question | Chosen | Rejected |
|---|---|---|
| Native code of the PC | **Move `TunerHost` and the JNI file to a portable library, `bridge/`** | A second bridge for the PC: 33 functions written twice |
| Playback | **miniaudio, the file loaded in memory** | `javax.sound.sampled`: a second way to handle devices, next to the one the microphone and the piano need, and 24-bit support not verified. Streaming from disk: a thread and a ring buffer, for takes of a few minutes |
| Windows functions | **Direct calls in our DLL** | JNA: one more library for 3 calls. `explorer /select,` breaks on commas and quotes |
| Settings on the PC | **`java.util.Properties` file** | DataStore: more `androidx` files, for six values |

## Decision

### Native library

```
bridge/                  md_bridge, muffledduck::bridge: TunerHost, ToneRenderer, ClipRenderer. Tested on the PC
bridge/jni/              JniBridge.cpp, JniPlatform.hpp: compiled into both JNI libraries, no logic
android/.../cpp/         Oboe classes, JniPlatformAndroid.cpp                      -> libmuffledduck_jni.so
apps/pc/native/          JniPlatformPc.cpp, PcJni.cpp, WindowsShell.cpp            -> muffledduck_jni.dll / .so
audio/                   MiniaudioOutput, next to MiniaudioCaptureSource
```

- Target `muffledduck_jni` (shared), option `MD_BUILD_PC_JNI`, off by default. `audio/` builds miniaudio with that option too. It needs `find_package(JNI)`.
- It is built in its own folder, `build/pc`, with `CMAKE_MSVC_RUNTIME_LIBRARY=MultiThreaded`: the C++ runtime is inside the DLL. Skiko's DLL is
  built the same way (its import table lists only Windows DLLs). CI checks ours with `dumpbin /dependents`.
- Output: `apps/pc/build/native/windows-x64/` or `linux-x64/`, which Gradle packages. On the PC `loadNativeLibrary()` is `System.load` of the full path,
  from `compose.application.resources.dir`, or `md.native.dir` in tests. No search path is involved.

```cpp
namespace muffledduck::bridge {
enum class LogLevel { Info, Warning, Error };
class ILog { public: virtual ~ILog() = default;
    /// Any thread but the audio thread. Never a recording's name or path.
    virtual void write(LogLevel level, const std::string& line) noexcept = 0; };

/// Today's class, with Android taken out. Everything else as is.
class TunerHost { public:
    using MicrophoneFactory = std::function<std::unique_ptr<audio::IAudioSource>()>;
    TunerHost(MicrophoneFactory microphone, ILog& log);   // log must outlive it
};

class IToneOutput { public: virtual ~IToneOutput() = default;
    virtual bool start() = 0;  virtual void stop() = 0;                         // control thread
    virtual void setGainDb(float db) noexcept = 0;  virtual void setToneHz(float hz) noexcept = 0;
    virtual void setToneOn(bool on) noexcept = 0; };                            // any thread

/// The chain of today's Android AudioEngine (tone, gain), without a device. Used by both.
class ToneRenderer final : public audio::IAudioRenderer { /* setGainDb, setToneHz, setToneOn */ };

/// Plays samples held in memory, mono (to both sides) or stereo, at the file's own rate: prepare() gets that rate from
/// MiniaudioOutput, which was given clip.sampleRate, and miniaudio converts to the device's. Silent unless playing.
/// Throws std::invalid_argument for more than 2 channels, no sound, or a rate outside 8000 to 192000 Hz.
class ClipRenderer final : public audio::IAudioRenderer { public:
    explicit ClipRenderer(io::WavData clip);
    void setPlaying(bool playing) noexcept;  void seek(double seconds) noexcept;   // any thread: atomics
    [[nodiscard]] double positionSeconds() const noexcept;  [[nodiscard]] double durationSeconds() const noexcept;
    [[nodiscard]] bool ended() const noexcept; };

namespace jni {   // implemented once per JNI library
ILog& log();
std::unique_ptr<audio::IAudioSource> makeMicrophone();
std::unique_ptr<IToneOutput> makeToneOutput();
} }

namespace muffledduck::audio {
class IAudioRenderer { public: virtual ~IAudioRenderer() = default;
    /// Control thread, while render() does not run. May allocate.
    virtual void prepare(double sampleRate, std::size_t maxFrames) = 0;
    /// Audio thread. Fills all of it, interleaved. No allocation, lock or log. Any size: works in blocks of maxFrames.
    virtual void render(std::span<float> stereo) noexcept = 0; };

/// Default output through miniaudio, which follows a change of default device by itself. Control thread.
class MiniaudioOutput { public:
    enum class Backend { System, Null };   ///< Null: no sound, for tests.
    /// renderer must outlive it, and is called at this rate, whatever the device's.
    explicit MiniaudioOutput(IAudioRenderer& renderer, double sampleRate = 48000.0, Backend backend = Backend::System);
    bool start();                       ///< False if there is no output: see lastError(). Repeating it is safe.
    void stop();                        ///< After it, render() is no longer called.
    [[nodiscard]] bool isRunning() const noexcept;    ///< Any thread. False once the device is lost.
    [[nodiscard]] std::string lastError() const; };
}
```

- `pathFromUtf8` builds the path from a `std::u8string`. `TunerHost::wavDurationMs` and `orFallback` stop calling `path.string()`, which throws on Windows
  for some names, and also cut a message at `\` or a drive letter: Windows paths must not reach the log.
- The PC's `ILog` keeps up to 200 lines behind a lock. Kotlin collects them once a second and on closing, so one writer owns the log file.

- **Files that can be played:** what `io::readWav` reads (16 and 24-bit, 32-bit float), up to 1 hour, within the limits of `ClipRenderer`. `clipOpen` gives 0
  for any other, with a log line, and the row says "Cannot be played now."
- **A computer without any sound system:** miniaudio then falls back to a "null" device, which looks like a silent microphone that works (read in its source;
  the case of a Linux CI machine). Input and output refuse it: `start()` is false, with an error. Tests ask for it by name.

### Microphone lost or changed

miniaudio reopens the stream on the new default device, and says so (`ma_device_notification_type_rerouted`). In its Windows code it stops the
stream first, so no sound arrives meanwhile (read in 0.11.26). `MiniaudioCaptureSource` then calls `sink.prepare(sampleRate())`, exactly what Oboe's
class does. `TakeRecorder` already ends a take there.

| Event | Take | Tuner |
|---|---|---|
| Other default microphone | Ends at once, saved, notice | Goes on with the new one |
| Unplugged, no other | Ends after 2 s without sound, saved, notice | Banner with **Try again** within 1 s |
| Plugged in again | | miniaudio restarts, or **Try again** |

```kotlin
class AudioController {   // new, main thread. The phone never calls them
    /** Once a second: compares the engine with the status, so that a lost or returned microphone shows. */
    fun checkInput()
    /** "Try again": reopens an input that is not running. */
    fun retryInput()
}
class RecordController {
    /** The computer slept: ends a take, saved with the notice. Nothing if there is none. */
    fun interrupt()
}
```

On the PC `setMicPermission(true)` is constant, `CallMonitor` always answers false.

### PC adapters

Package `com.muffledduck.app.pc`, in `apps/pc`.

```kotlin
/** Functions of the DLL. Paths are UTF-8 bytes. A handle is 0 if it failed. */
internal object PcNative {
    external fun drainLog(): ByteArray?                       // lines, or null
    external fun musicFolder(): ByteArray?                    // SHGetKnownFolderPath. Null on Linux: ~/Music
    external fun showInFolder(path: ByteArray): Boolean       // SHOpenFolderAndSelectItems, on a thread of its own with COM
    external fun keepAwake(on: Boolean)                       // PowerSetRequest, display and system: not tied to a thread
    /** Time this computer has slept since it started. Any thread. Linux: CLOCK_BOOTTIME minus CLOCK_MONOTONIC. */
    external fun sleptMs(): Long
    external fun clipOpen(path: ByteArray): Long              // audio-control thread; main thread to replay a closed clip (amended)
    external fun clipPlay(clip: Long): Boolean                // reopens a lost device
    external fun clipPause(clip: Long)
    external fun clipSeekMs(clip: Long, ms: Long)
    external fun clipPositionMs(clip: Long): Long
    external fun clipDurationMs(clip: Long): Long
    external fun clipState(clip: Long): Int                   // 0 paused, 1 playing, 2 at the end, 3 device lost
    external fun clipClose(clip: Long)
}
/** Looks at clipState 10 times a second while playing. End: back to 0. Lost: paused. Both call onStopped(false). */
class PcFilePlayer(scope: CoroutineScope, log: (String) -> Unit) : FilePlayer
/** Opens the folder instead if the file is gone. If nothing opens: a log line. Works off the main thread. */
class FolderSharer(show: (File) -> Boolean, openFolder: (File) -> Boolean, scope: CoroutineScope, log: (String) -> Unit) : RecordingSharer
/** Updates show at once and are written on [writer], to a temporary file that then replaces the old one. Unreadable: defaults and a log line. */
class FileSettingsStore(file: File, scope: CoroutineScope, writer: CoroutineDispatcher, log: (String) -> Unit) : SettingsStore { fun flush() }
/** muffledduck.log, and muffledduck.previous.log for the run before. Any thread. Never throws. */
class LogFile(folder: File) { fun write(line: String) }
/** A FileLock, which Windows frees if the app is killed. Null: another copy has it. */
class SingleInstance private constructor() : AutoCloseable { companion object { fun acquire(folder: File): SingleInstance? } }
/** The phone's AppForeground for the PC: runs from start to closing, whatever the window does. */
class PcLoop(audio: AudioController, record: RecordController, scope: CoroutineScope, frames: MonotonicFrameClock,
             sleptMs: () -> Long, drainLog: () -> Unit) { fun start() }
/** Ends the take, closes the microphone, writes settings and log, then calls [exit]. After [limitMs] it logs that the save was given up, then calls [exit]. */
class Closing(audio: AudioController, record: RecordController, engine: ExecutorService, finish: () -> Unit,
              limitMs: Long = 4500, log: (String) -> Unit, exit: () -> Unit) { fun close() }   // main thread; a second call is ignored
```

- **Folders:** settings, log and lock in `%LOCALAPPDATA%\MuffledDuck` (Linux: `~/.local/share/MuffledDuck`); recordings in `<Music>\MuffledDuck`, through the
  existing `RecordingStore`. An access refused is a take that cannot start.
- **Main thread:** Swing's. `postToMain` is `SwingUtilities.invokeLater`, the scope is `MainScope()`. The `audio-control` thread is as on the phone.
- **Loop:** `IntervalFrameClock(8)`, because Windows timers are late by up to 16 ms. It is not tied to drawing, so a minimized window changes nothing.
  Each turn calls `record.pollOnce`; each second `audio.checkInput()` and the log.
- **Sleep:** each turn compares `sleptMs()` with the turn before. More than 500 ms added means that the computer slept: `record.interrupt()`. On Windows it is
  `GetTickCount64()`, which counts sleep, minus `QueryUnbiasedInterruptTime()`, which does not. Setting the clock changes neither, and a long pause of the
  process changes both alike, so neither ends a take. `System.nanoTime()` was not chosen: whether it counts sleep could not be confirmed, and it
  cannot tell a pause from sleep. At most a fraction of a second recorded after waking is in the file.
- **Closing:** `record.setForeground(false)`, then `audio.setForeground(false)`, as on the phone, both queued on `audio-control`. A task queued after them
  says when they are done. A separate daemon thread enforces the limit: it
  writes "closing: gave up after 4500 ms, take in progress: true/false" on yet another thread, waits for it 500 ms at most, since the disk may be what
  hangs, and ends the app. Total: 5 s. `exit` is `Runtime.halt(0)`, so nothing can block the end; files are already
  synced. What was not renamed stays `.part`, and is recovered at the next start.
- **Second copy:** checked first in `main`, before the log is rotated. A Swing message box, then the end.
- **Command line, for CI,** like the phone's launch extras: `--tool <id>`, `--test-tone <Hz>`, `--data <folder>` (replaces both folders), `--record`, and
  `--report <folder> --seconds <n>`: after n seconds writes the reading, the frame times, the renderer and a picture of the window, then closes normally.

## Tests

| Where | What |
|---|---|
| **C++, `tests/bridge/`** | `ToneRenderer`: 440 Hz within 1 cent, level within 0.1 dB of today's chain, same output for blocks of 64 and 1000 frames, no jump at note on and off. `ClipRenderer`: a 24-bit file comes out within 0.01 dB, mono on both sides; pause is silent; seek within 1 ms; ends once. A 44.1 kHz file asks for 44.1 kHz and gives its 440 Hz within 1 cent; 3 channels and 4 kHz are refused. `TunerHost` with a fake microphone: test tone within 1 cent; take, duration and file names with accents and an emoji; no path in the log, with `/` and `\` |
| **C++, `tests/engine/`** | Existing: `prepare()` during a take ends it, `InputChanged`. `MiniaudioOutput` on the null device: at 44100 the renderer is prepared at 44100, and asked for 1 s of sound per second, within 5%; no call after `stop()` |
| **JVM** | Settings: round trip, damaged file. Player: end, lost, failed, close during open. Loop with fake times: sleep ends the take; a 10 s pause without sleep and a changed clock do not; once a second. Closing: with a take, idle, starting, a blocked engine (ends within 5.5 s, with its log line), a blocked log too (ends all the same), twice. Second lock refused in a second process, free after a kill. Sharer: file, folder, nothing. `checkInput`, `retryInput`, `interrupt`. No name in any log line |
| **JVM with the real library, Linux and Windows** | `clipOpen`: 44.1 kHz stereo gives the right length; 3 channels and a damaged file give 0. `sleptMs` does not grow over 1 s awake. Take of the 440 Hz tone for 3 s: length within 0.1 s, pitch within 1 cent, `droppedSamples` 0. A killed process, then recovery. No microphone and no speakers: false, no crash |
| **CI, packaged app on Windows** | `--report` with the tone: A4 within 1 cent. `--record`, close, start again: one take, no notice. Second copy: message, first one unharmed. Music folder moved in the registry to a path with accents |
| **By hand on the PC** | Everything marked PC in the design |

A change of device cannot be tested without devices: that code is one call, checked by hand (AC21).

## Answers to T1 to T6

- **T1: yes.** Same patterns, same formatter, user's language. Checked by screenshots, one in French.
- **T2: yes**, with miniaudio's notification. See the table above.
- **T3: yes.** Time, end and limit come from the loop and the C++ recorder, not from drawing.
- **T4: it always ends**, from the time slept that the system reports, whatever the driver does. Laptops with *Modern Standby* may count it differently: checked by
  hand (AC22). If the sound stops for 2 s, `TakeRecorder` ends the take in any case.
- **T5:** normally an error: Mozilla's logs show "access denied" from the same Windows call. Whether some drivers give silence is not documented. The
  app cannot tell silence from a quiet room, so the limit in the design stays.
- **T6: yes, byte for byte** ([ADR 0006](0006-pc-app-build-and-shared-ui.md#phone-baseline-ac1-ac3)).

## Consequences

- The phone's native code is reorganized (`TunerHost`, tone). Its emulator tests cover it; they run after task 5.
- The ImGui app also gets the notification of a changed microphone, which it can ignore: its engine is prepared again.
- A clip uses 0.4 MB of memory per second of stereo, half in mono: about 25 MB for a take of 2 minutes, 350 MB for one of 30. Files over 1 hour are
  refused: "Cannot be played now."
- **Amended during 002-08 (Production Manager, 2026-12-23):** a clip is closed at its end and after 30 s of pause, so that the PC can sleep. Playing it again opens the
  file on the main thread: 38 to 62 ms measured for a take of 2 minutes, up to 0.9 s for one of 30. Accepted, since takes last a couple of minutes.
- **Assumptions:** opening an output takes under 0.2 s; the Java runtime brings its own copy of the Visual C++ files (checked by the smoke test);
  `SHOpenFolderAndSelectItems`, `PowerSetRequest`, `GetTickCount64` and `QueryUnbiasedInterruptTime` behave as remembered, since Microsoft's documentation cannot be opened from the container.

Sources: [miniaudio 0.11.26](https://raw.githubusercontent.com/mackron/miniaudio/0.11.26/miniaudio.h) (`OnDefaultDeviceChanged`,
`ma_device_reroute__wasapi`), [Mozilla bug 1752163](https://bugzilla.mozilla.org/show_bug.cgi?id=1752163) (seen as a search summary),
[Skiko software renderer](https://jetbrains.github.io/skiko/skiko/org.jetbrains.skiko/-graphics-api/-s-o-f-t-w-a-r-e_-f-a-s-t/index.html).
