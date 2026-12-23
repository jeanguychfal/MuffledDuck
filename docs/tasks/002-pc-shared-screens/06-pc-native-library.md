# Task 002-06: PC native library

- **Feature branch:** `feature/002-pc-shared-screens`
- **Task branch:** `task/002-pc-shared-screens-06`
- **ADR:** [0007](../../adr/0007-pc-audio-and-adapters.md), sections "Native library", "Microphone lost or changed", "PC adapters" (`PcNative`) and "Tests"
- **Design:** [design](../../design/002-pc-shared-screens.md): "Microphone", "Speakers"; AC15, AC21, AC22, AC24, AC26 to AC30, AC38
- **Needs:** 002-05

## Goal

`muffledduck_jni` for Windows and Linux: microphone, output, clips and the Windows functions.

## Files

Only these may change, plus the dev log `docs/devlog/002-06.md`. The short names (`A/`, `S/`, `F/`, `P/`, `PT/`, `AT/`) are explained at the
top of [ADR 0006, Tasks](../../adr/0006-pc-app-build-and-shared-ui.md#tasks).

- Create `audio/include/muffledduck/audio/MiniaudioOutput.hpp`, `audio/src/MiniaudioOutput.cpp`, `apps/pc/native/{CMakeLists.txt,JniPlatformPc.cpp,PcJni.cpp,PcShell.hpp,WindowsShell.cpp,LinuxShell.cpp}`,
  `P/pc/PcNative.kt`, `PT/pc/NativeLibraryTest.kt`, `tests/engine/MiniaudioOutputTest.cpp`
- Change `CMakeLists.txt`, `audio/CMakeLists.txt`, `audio/src/MiniaudioCaptureSource.cpp`, `tests/CMakeLists.txt`, `apps/pc/build.gradle.kts`, `.github/workflows/ci.yml`

## To do

1. Write `MiniaudioOutput`, and make `MiniaudioCaptureSource` report a rerouted device. Refuse miniaudio's "null" device in both.
2. Write the JNI library and `PcNative.kt`. Static C++ runtime; CI checks the DLL with `dumpbin /dependents`.
3. Build it in `pc-linux` and `pc-windows`, and test it from the JVM as the ADR lists.
4. Run the Windows check on the branch (`scope=pc-windows`) before the review.

## Done when

- [ ] AC15, AC20 and AC27, AC29, AC38: the native parts in the ADR's test table
- [ ] AC31 (part): the DLL needs only Windows' own DLLs
- [ ] AC37: the Dear ImGui app still builds
- [ ] `pc-linux` and `pc-windows` pass on the pushed branch
- [ ] Reviewer approved, dev log written

## Out of scope

The window, the Kotlin adapters.
