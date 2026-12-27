# Engineering practices

## SOLID, applied to this codebase

| Principle | How it shows up here |
|---|---|
| **S**ingle responsibility | `Gain` only scales audio. `YinPitchDetector` only estimates a period; `PitchStabilizer` only steadies the display; `AnalysisEngine` only moves samples to analysis and results to the UI. `OboeInputSource` only connects Oboe to a sink. The JNI bridge only forwards calls. |
| **O**pen/closed | A new plugin is a new class implementing `IAudioProcessor` in its own `plugins/<name>` library. A new audio input is a new `IAudioSource`. A new Android tool is a new `Tool` plus one `ToolRegistry` entry. Existing code doesn't change. |
| **L**iskov substitution | Any `IAudioProcessor` can stand wherever another one can: a chain inside a chain, a test double inside a chain. All honor the same lifecycle and real-time contract. |
| **I**nterface segregation | `IAudioProcessor` holds only what every processor needs. Optional abilities (parameters, presets, state) will be separate interfaces rather than a fat base class. |
| **D**ependency inversion | Hosts and chains depend on the `IAudioProcessor` abstraction, not on concrete plugins. The engine depends on `IAudioSource`/`IAudioSink`, not on miniaudio or Oboe. On Android the app depends on the Kotlin `TunerEngine` and `AudioEngine` interfaces, not on the JNI classes, so the controller and UI are tested with fakes. |

## Testing

- Every core class and plugin has unit tests in `tests/`, mirroring the source layout: one test program per
  library (`md_tests_<library>`, declared in `tests/CMakeLists.txt`).
- DSP is tested **numerically**: level (RMS/peak), frequency (zero crossings, later FFT), continuity
  across blocks, smoothing (no jumps), edge values (silence, clamping).
- Bug fix ⇒ first a failing test that reproduces it.
- Shared test helpers live in `tests/support/`.
- Pitch detection is checked against synthetic signals (pure, detuned, harmonic-rich, instrument-like,
  noise, silence) and against real recordings in `tests/golden/`. The FFT is checked against pocketfft.
- Threaded code (ring buffer, triple buffer, engine) has two-thread stress tests and deterministic
  single-thread tests (`AnalysisEngine::analyzeOnce()` without the thread).
- Android: JVM tests for logic (fakes for the engines), Robolectric for Compose UI and Roborazzi
  screenshots, and device tests (`androidTest/`) for JNI, the microphone and the app lifecycle,
  run on an emulator in CI, at night.
- Screen tests of the PC never call `waitUntil` of Compose: in 1.7.3 it never times out there, so a condition that
  never holds hangs the CI job. Call `waitFor` (`TracksScreenTest.kt`), which fails.

### Test budget

- **Each rule once, at the lowest level that can check it**: C++ library, then Kotlin logic, then screen, then whole app.
  A higher level checks only what it adds (the call reaches the library, the button calls the controller), not the
  rule again.
- **Three to five whole-app tests per feature** (`PcTracksTest`, `androidTest/`...), all its parts together: the main path, and
  what no lower level can see.
- The PC and the phone run the same `shared/` code: test it in one of the two, not in both. The other tests only its own
  adapters and layouts.
- Setup is shared (`tests/support/`, `shared/src/testFixtures/`), never copied into a new test class.
- As a guide, no more than about one line of test per line of app code. More is fine for a risk that you can name.

## C++ coding standard

### Naming

| Element | Style | Example |
|---|---|---|
| Class data members | `m_` prefix + camelCase | `m_phase`, `m_sampleRate` |
| Fields of plain aggregate structs (public data only, no invariants) | camelCase, no prefix | `ProcessSpec::sampleRate` |
| Local variables, parameters | camelCase | `numFrames` |
| Functions, methods | camelCase | `setGainDb()` |
| Types (classes, structs, enums) | PascalCase | `ProcessorChain` |
| Interfaces | `I` + PascalCase | `IAudioProcessor` |
| Constants | `k` + PascalCase | `kRampSeconds` |
| Namespaces | lowercase | `muffledduck::core` |
| Files | named after their main type | `Gain.hpp`, `Gain.cpp`, `GainTest.cpp` |

### `auto`

Write the type. Use `auto` only when the type is long and obvious from context, such as iterators.

```cpp
const float sample = amplitude * value;          // yes
const auto sample = amplitude * value;           // no
for (auto it = map.begin(); it != map.end(); ++it) // ok: iterator
```

### Braces

Always use braces on `if`, `else`, `for`, `while` and `do`, even for a one-line body.

```cpp
if (numFrames == 0) {
    return;
}
```

`.clang-format` has `InsertBraces: true`, so formatting adds any missing braces.

### Namespaces

One namespace per module, nested under `muffledduck`: `muffledduck::core`, `muffledduck::dsp`,
`muffledduck::profiles`, `muffledduck::audio`, `muffledduck::engine`, `muffledduck::edit`, `muffledduck::mix`,
`muffledduck::tune`, `muffledduck::tempo`, `muffledduck::beat`,
`muffledduck::bridge`, `muffledduck::plugins`, `muffledduck::io`, `muffledduck::cli`,
`muffledduck::desktop`, `muffledduck::pc`, `muffledduck::android`.
No `using namespace` in headers.

### Other conventions

- C++20. Warnings are errors in CI (`-Wall -Wextra -Wpedantic -Wconversion ...`, `/W4` on MSVC).
- Formatting: `.clang-format` (Google-based, 4-space indent, 120 columns).
- Headers in `include/muffledduck/<module>/`, sources in `src/`.
- `[[nodiscard]]` on queries, `noexcept` on everything real-time.
- No raw `new`/`delete` (one documented exception: the JNI handle in `JniBridge.cpp`).

## Handled errors

An error that the code handles writes one log line with its cause, never on the audio thread or per frame, and never with
names the user typed. Portable Kotlin takes `log: (String) -> Unit`; see [ADR 0005](adr/0005-recording-in-the-app.md#error-log).

## Workflow

Features follow [team/README.md](team/README.md), with one pull request into `main` per usable part. For anything else:

1. Branch from `main` (`claude/<topic>`).
2. Small commits with clear messages.
3. Push. CI tests what changed.
4. Pull request into `main`. CI tests everything and must be green. Merging publishes a new APK.
