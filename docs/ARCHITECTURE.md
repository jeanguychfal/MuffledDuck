# Architecture

Status: plan v1 (real-time tuner and live spectrum) implemented. The plan and its reasons are in
[brainstorm/plan-v1-realtime.md](brainstorm/plan-v1-realtime.md).

## Layers

```
Front ends  apps/cli (pitch, tuner)  ·  apps/desktop (ImGui)  ·  android/ (Compose + JNI)
                  │ read results: TunerReading, SpectrumSnapshot · send commands
Engine      engine/  AnalysisEngine (ring buffer, analysis thread, triple buffers) · TunerService
                  │ audio::IAudioSink / IAudioSource
Adapters    audio/  SyntheticSource · WavFileSource · MiniaudioCaptureSource (desktop)
            android/.../OboeInputSource (Android)
                  │
Analysis    profiles/  guitar · tenor sax (B♭) · piano: ranges, windows, transposition, strings
            dsp/       Fft · Window · YinPitchDetector · NoteMath · MedianFilter · PitchStabilizer
                       SpectrumAnalyzer · SignalGenerator      (pure: no I/O, no threads, no UI)

Plugins     plugins/gain (future: plugins/<name>)  ── each implements core::IAudioProcessor
I/O         io/  WAV read/write (desktop and tests)
Core        core/  IAudioProcessor · ProcessorChain · AudioBuffer(View) · LinearSmoother · Decibels · SineGenerator
```

Dependencies only point **down**. `dsp` and `core` depend on nothing but the C++ standard library;
`profiles` depends on `dsp`; `engine` on `dsp`, `profiles` and the `audio` interfaces. No library
knows about a front end. The engine does not know where audio comes from: the microphone on the
desktop (miniaudio) and on Android (Oboe) are two small adapters behind `audio::IAudioSource`.

## Threads of the tuner (same on every platform)

```
audio thread ──onAudio()──► SpscRingBuffer ──► analysis thread ──publish──► TripleBuffer ──► UI thread
 (miniaudio / Oboe /        lock-free,          AnalysisEngine::analyzeOnce   lock-free,      pollTuner(),
  test tone / WAV)          no allocation       YIN + stabilizer every 20 ms  latest value    pollSpectrum()
                                                FFT only if spectrum enabled
```

- The audio callback **only copies samples** into the ring buffer (and wakes the analysis thread): no
  allocation, lock, I/O or log.
- The analysis thread sleeps until the audio thread wakes it, once per hop of new audio (50 times a
  second), through `std::atomic::wait`/`notify_one`: a futex, no lock, and the audio thread never
  blocks (the same mechanism as Android's own audio FIFOs).
  It may allocate (e.g. when the instrument changes the window size).
- The UI reads the newest result through a triple buffer: neither side ever waits.
- `TunerService` starts and stops a source and the analysis thread together; front ends use it.

### Window sizes (from the instrument profile)

| Profile | Window at 48 kHz | Lowest note searched | Delay to first reading |
|---|---|---|---|
| Guitar | 2048 samples (43 ms) | 60 Hz | ~45 ms |
| Tenor sax | 2048 | 90 Hz | ~45 ms |
| Piano | 4096 (85 ms) | 26 Hz (below A0) | ~90 ms |

Other sample rates scale the window and round up to a power of two. The spectrum uses an 8192-point
FFT at 48 kHz (5.9 Hz per bin) with a Hann window.

## Android app

```
MuffledDuckApplication  creates once: AudioController(NativeTunerEngine, NativeAudioEngine), settings store
        │  ProcessLifecycleOwner → setForeground()
MainActivity            permission → setMicPermission(); hosts MuffledDuckApp (Compose)
        │
MuffledDuckApp (shell)  ToolRegistry → NavigationSuiteScaffold (bottom bar portrait, rail landscape)
        │  visible tool → AudioController.setNeeds(tool.needs)
Tools                   Tuner · Spectrum · Piano · Settings: portrait + landscape layouts, no resources
```

- **Screens never own resources.** The microphone runs while the app is in the foreground, the
  permission is granted and the visible tool needs readings. Rotation recreates the Activity (no
  `configChanges`), but the audio lives in the Application, so the stream continues.
- `AudioController` decides on the main thread; opening, retuning and closing streams (Oboe calls that
  can take a while) run one after the other on an `audio-control` thread, so the UI never waits.
  Every decision and its duration is logged: `adb logcat -s MuffledDuck`.
- Readings are polled from the engine once per display frame (`VsyncFrameClock`: Choreographer vsync on a
  thread of its own, so a busy UI thread does not delay it) and published
  as `StateFlow`s; Compose screens only collect them. The spectrogram is drawn from a history of
  every spectrum polled, so its time axis stays right even when the screen drops frames.
- Tools declare their needs (`TunerReadings`, `Spectrum`, `ToneOutput`). The FFT only runs while a tool
  that shows the spectrum is visible.
- **Layout from the window size** (`toolLayoutFor`): landscape when the window is wide and short (or
  expanded). Landscape hides the settings behind a ⚙ bottom sheet and the system bars.
- Settings (instrument, A4, written/concert, theme) live in one DataStore-backed `SettingsStore`
  shared by all tools.
- JNI is thin: `NativeTunerEngine.kt` ↔ `TunerHost` (C++) packs readings into float arrays.

## Desktop app

`apps/desktop`: Dear ImGui + ImPlot on GLFW/OpenGL 3, a developer tool with the same tabs
(Tuner · Spectrum · Settings) over one `TunerService`. The window is resizable: the Tuner tab stacks
its views when narrow, like the phone in portrait.

## Key abstractions

### `core::IAudioProcessor`

```cpp
virtual void prepare(const ProcessSpec& spec) = 0;     // allocate here
virtual void process(AudioBufferView buffer) noexcept = 0; // real-time, in place
virtual void reset() noexcept = 0;                     // clear state, no allocation
virtual std::string_view name() const noexcept = 0;
```

Every plugin, generator and chain is an `IAudioProcessor`, so hosts handle them all the same way.

### `core::ProcessorChain`

Runs processors in series and is itself an `IAudioProcessor` (Composite pattern), so chains can be nested.

### `core::AudioBufferView` / `core::AudioBuffer`

- `AudioBufferView`: non-owning, **planar** (one array per channel) float audio. What `process()` receives.
- `AudioBuffer`: owning storage for tests, the CLI and host scratch buffers.

Hosts adapt their native format (e.g. Oboe's interleaved stream) to planar views.

### Parameters

For now each plugin exposes typed setters (`Gain::setGainDb`) backed by `std::atomic`, safe to call
from the UI thread. A generic parameter system (IDs, ranges, automation, presets) will be designed when
there are several plugins. That is an open topic.

## Real-time rules (audio thread)

Inside `process()` and anything it calls:

- no memory allocation or deallocation
- no locks, no waiting, no system calls, no I/O, no logging
- no exceptions (functions are `noexcept`)
- parameter changes arrive through atomics and are smoothed to avoid clicks

## Open design questions

- Which plugins come first, and do any need sidechain / multiple buses?
- Parameter model and preset format.
- Plugin format(s) on the desktop (CLAP / VST3).
- Offline track (separation, transcription): see the plan's deferred section.
