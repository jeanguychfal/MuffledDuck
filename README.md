# MuffledDuck

MuffledDuck is an audio project: a set of sound plugins built on portable C++ signal-processing libraries.
It targets **PC** (Windows, Linux) and **Android** (first test device: Samsung Galaxy A17). The app has the
same screens on the phone and on a Windows PC.

## Status

**Plan v1 is in place: a real-time tuner and live spectrum** for guitar and tenor sax (B♭), on
the phone and on the PC, from one tested C++ engine
([plan](docs/brainstorm/plan-v1-realtime.md)).

| What | Where it runs |
|---|---|
| C++ libraries + unit tests | Claude cloud sessions, GitHub Actions (Linux GCC/Clang, Windows MSVC) |
| `muffledduck-cli`: `pitch` of WAV files, live `tuner` in the terminal, test tones | Windows, Linux |
| `muffledduck-desktop`: tuner, spectrum and settings tabs (developer tool) | Windows, Linux |
| Android app: Tuner, Spectrum, Record, Edit, Piano and Settings tools | Built by GitHub Actions, tested on an emulator every night, installed from GitHub Releases |
| PC app: the same six tools, from the same screens | Windows: a zip from GitHub Releases, nothing else to install. Linux: built and tested in CI, not packaged |

## Repository layout

```
core/        Audio abstractions: IAudioProcessor, ProcessorChain, buffers, smoothing, test signals
dsp/         Pure DSP: FFT, windows, YIN pitch detection, note math, smoothing, spectrum, test signals
profiles/    Instrument profiles: guitar, tenor sax (B♭)
audio/       Audio inputs behind IAudioSource: synthetic, WAV file, desktop microphone and output (miniaudio)
engine/      Lock-free ring buffer, analysis thread, result publishing (shared by every front end)
plugins/     One library per plugin (gain/ for now), each depends only on core
io/          File I/O (WAV), kept out of core so mobile builds don't need it
apps/cli/    Command line: pitch of WAV files, live terminal tuner, tone generation, Gain
apps/desktop/ Desktop GUI (Dear ImGui + ImPlot): tuner, spectrum, settings
bridge/      What the two apps call from Kotlin, over the C++ libraries (JNI)
shared/      Kotlin shared by the two apps: all screens, controllers, models
android/     Android app: the shared screens + JNI + Oboe around the same C++ libraries
apps/pc/     PC app (Compose): the shared screens, miniaudio, Windows adapters; its own Gradle build
third_party/ Headers of others, kept here so that a build does not download them (miniaudio, pocketfft)
tests/       GoogleTest unit tests for every library, golden recordings
docs/        Plan, pipeline, architecture, engineering rules, PC testing and Android guides
```

## Quick start (Windows)

Needs Visual Studio 2022 with "Desktop development with C++". Double-click, or run in a terminal:

- `build.bat`: configures, builds (Release) and runs the unit tests
- `run_desktop.bat`: starts the desktop tuner and spectrum (`run_desktop.bat --synth 110 --timbre guitar` without a microphone)
- `run.bat`: passes its arguments to `muffledduck-cli` (`run.bat tuner`, `run.bat pitch file.wav`), or without arguments runs a small demo
- `generate_vs.bat`: generates `build\windows\MuffledDuck.sln` from the CMake files and opens it in Visual Studio

**How to test everything on the PC: [docs/TESTING_ON_PC.md](docs/TESTING_ON_PC.md).**

### Debugging in Visual Studio

The solution is **generated** from `CMakeLists.txt`. It is not stored in git. Change the CMake files, not the `.sln`.
Visual Studio re-runs CMake by itself when a `CMakeLists.txt` changes.

- `muffledduck-desktop` is the startup project: **F5** opens the tuner on the default microphone.
  `muffledduck-cli`'s F5 arguments are `tuner --synth 110 --timbre guitar --seconds 10`
  (change them in the project's *Properties → Debugging → Command Arguments*).
- Good first breakpoints: `YinPitchDetector::detect` (dsp/src/YinPitchDetector.cpp),
  `AnalysisEngine::analyzeLocked` (engine/src/AnalysisEngine.cpp) and `Fft::transform` (dsp/src/Fft.cpp).
- Unit tests: *Test → Test Explorer* lists all GoogleTest tests. Run or debug them one by one.
- Use the **Debug** configuration to step through code. Release is optimized and skips lines.

## Quick start (any platform)

Requirements: CMake 3.22+, a C++20 compiler, Ninja (optional).

```bash
cmake --preset dev
cmake --build --preset dev
ctest --preset dev
```

Make a guitar-like test tone, read its pitch, then run the live tuner:

```bash
./build/dev/apps/cli/muffledduck-cli --tone 82.41 --timbre guitar --seconds 2 e2.wav
./build/dev/apps/cli/muffledduck-cli pitch --instrument guitar e2.wav
./build/dev/apps/cli/muffledduck-cli tuner                 # microphone; Ctrl+C stops
./build/dev/apps/desktop/muffledduck-desktop --synth 110    # GUI with a test tone
```

## Windows app

Download `MuffledDuck-<version>-windows.zip` from GitHub Releases: see
[docs/TESTING_ON_PC.md](docs/TESTING_ON_PC.md#the-muffledduck-app-on-windows). To build it, with JDK 21, CMake
and Visual Studio 2022:

```bat
cmake -S . -B build\pc -A x64 -DMD_BUILD_PC_JNI=ON -DMD_BUILD_TESTS=OFF -DMD_BUILD_APPS=OFF -DCMAKE_MSVC_RUNTIME_LIBRARY=MultiThreaded
cmake --build build\pc --config Release --target muffledduck_jni
android\gradlew -p apps\pc createDistributable
```

## Android

Install the latest build on a phone: see [docs/ANDROID_SETUP.md](docs/ANDROID_SETUP.md).

## Documentation

- [docs/team/README.md](docs/team/README.md): how features are built by the agent team (`/feature`)
- [docs/PRODUCT.md](docs/PRODUCT.md): vision, features and Product Owner decisions
- [docs/adr/README.md](docs/adr/README.md): technical decisions
- [docs/brainstorm/plan-v1-realtime.md](docs/brainstorm/plan-v1-realtime.md): plan v1 (tuner and spectrum)
- [docs/TESTING_ON_PC.md](docs/TESTING_ON_PC.md): the Windows app and its checks by hand, and the developer programs
- [docs/PIPELINE.md](docs/PIPELINE.md): how code goes from a Claude cloud session to your phone
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): modules, interfaces, real-time rules
- [docs/ENGINEERING.md](docs/ENGINEERING.md): SOLID, testing and code conventions
- [docs/ANDROID_SETUP.md](docs/ANDROID_SETUP.md): phone setup, installing and updating builds, signing key
