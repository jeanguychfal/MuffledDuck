# Task 002-05: Portable native bridge, tone and clip

- **Feature branch:** `feature/002-pc-shared-screens`
- **Task branch:** `task/002-pc-shared-screens-05`
- **ADR:** [0007](../../adr/0007-pc-audio-and-adapters.md), sections "Native library" and "Tests" (`tests/bridge/`)
- **Design:** [design](../../design/002-pc-shared-screens.md): AC38
- **Needs:** 002-03

## Goal

The phone's native code without Android in it, so that the PC can use the same.

## Files

Only these may change, plus the dev log `docs/devlog/002-05.md`. The short names (`A/`, `S/`, `F/`, `P/`, `PT/`, `AT/`) are explained at the
top of [ADR 0006, Tasks](../../adr/0006-pc-app-build-and-shared-ui.md#tasks).

- Move `TunerHost.{hpp,cpp}` and `JniBridge.cpp` from `android/app/src/main/cpp/` to `bridge/include/muffledduck/bridge/`, `bridge/src/`, `bridge/jni/`
- Create `bridge/CMakeLists.txt`, `bridge/include/muffledduck/bridge/{ILog,IToneOutput,ToneRenderer,ClipRenderer}.hpp`, `bridge/src/{ToneRenderer,ClipRenderer}.cpp`,
  `bridge/jni/JniPlatform.hpp`, `audio/include/muffledduck/audio/IAudioRenderer.hpp`, `tests/bridge/{TunerHost,ToneRenderer,ClipRenderer}Test.cpp`
- Change in `android/app/src/main/cpp/`: `AudioEngine.{hpp,cpp}`, `CMakeLists.txt`; create `JniPlatformAndroid.cpp`
- Change `CMakeLists.txt`, `audio/CMakeLists.txt`, `tests/CMakeLists.txt`, `scripts/ci/affected.py`

## To do

1. Move `TunerHost` and the JNI file to `bridge/`, with `ILog` and the factories of the ADR.
2. Extract `ToneRenderer` from the phone's `AudioEngine`; the phone uses it, with the same sound.
3. Write `ClipRenderer`, with the sample rates and channels of the ADR.
4. Paths: `std::u8string`, and no path in any log line.

## Done when

- [ ] AC2, AC4, AC36 (native part), AC38 (native part)
- [ ] The C++ tests listed in the ADR for `tests/bridge/`, also under ThreadSanitizer for what crosses threads
- [ ] All C++ tests pass with the `dev` preset; the `Android APK` job passes
- [ ] The Production Manager starts a full CI run after the merge, for the emulator
- [ ] Reviewer approved, dev log written

## Out of scope

miniaudio output, PC library.
