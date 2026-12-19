# MuffledDuck

MuffledDuck is an audio project: a set of sound plugins built on portable C++ signal-processing libraries.
It targets **PC** (Windows, Linux) and **Android** (first test device: Samsung Galaxy A17).

## Status

The build, test and delivery pipeline is in place. It is shown with one plugin (Gain) and a test-tone source.
The real plugins come next.

| What | Where it runs |
|---|---|
| C++ libraries + unit tests | Claude cloud sessions, GitHub Actions (Linux GCC/Clang, Windows MSVC) |
| Desktop CLI (`muffledduck-cli`) | Linux, Windows |
| Android app (APK) | Built by GitHub Actions, installed from GitHub Releases |

## Repository layout

```
core/        Audio abstractions: IAudioProcessor, ProcessorChain, buffers, smoothing, test signals
plugins/     One library per plugin (gain/ for now), each depends only on core
io/          File I/O (WAV), kept out of core so mobile builds don't need it
apps/cli/    Desktop command-line host: processes WAV files offline
android/     Android app: Kotlin UI + JNI + Oboe real-time host around the same C++ libraries
tests/       GoogleTest unit tests for core, plugins and io
docs/        Pipeline, architecture, engineering rules, Android setup guide
```

## Quick start (Windows)

Needs Visual Studio 2022 with "Desktop development with C++". Double-click, or run in a terminal:

- `build.bat`: configures, builds (Release) and runs the unit tests
- `run.bat`: demo (generates a tone and a quieter copy, opens the folder), or passes its arguments to `muffledduck-cli`
- `generate_vs.bat`: generates `build\windows\MuffledDuck.sln` from the CMake files and opens it in Visual Studio

### Debugging in Visual Studio

The solution is **generated** from `CMakeLists.txt`. It is not stored in git. Change the CMake files, not the `.sln`.
Visual Studio re-runs CMake by itself when a `CMakeLists.txt` changes.

- `muffledduck-cli` is the startup project. **F5** runs it with `--tone 440 --seconds 2 --gain-db -12 debug_tone.wav`
  (change this in the project's *Properties → Debugging → Command Arguments*).
- Good first breakpoints: `SineGenerator::process` (core/src/SineGenerator.cpp) and `Gain::process`
  (plugins/gain/src/Gain.cpp).
- Unit tests: *Test → Test Explorer* lists all GoogleTest tests. Run or debug them one by one.
- Use the **Debug** configuration to step through code. Release is optimized and skips lines.

## Quick start (any platform)

Requirements: CMake 3.22+, a C++20 compiler, Ninja (optional).

```bash
cmake --preset dev
cmake --build --preset dev
ctest --preset dev
```

Generate a test tone, then lower it by 6 dB:

```bash
./build/dev/apps/cli/muffledduck-cli --tone 440 --seconds 2 tone.wav
./build/dev/apps/cli/muffledduck-cli --gain-db -6 tone.wav quieter.wav
```

## Android

Install the latest build on a phone: see [docs/ANDROID_SETUP.md](docs/ANDROID_SETUP.md).

## Documentation

- [docs/PIPELINE.md](docs/PIPELINE.md): how code goes from a Claude cloud session to your phone
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): modules, interfaces, real-time rules
- [docs/ENGINEERING.md](docs/ENGINEERING.md): SOLID, testing and code conventions
- [docs/ANDROID_SETUP.md](docs/ANDROID_SETUP.md): phone setup, installing and updating builds, signing key
