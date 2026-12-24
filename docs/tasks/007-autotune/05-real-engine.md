# Task 007-05: Real engine

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-05`
- **ADR:** [0013](../../adr/0013-autotune-sound.md), API (bridge and JNI), Tests; [0014](../../adr/0014-autotune-in-the-app.md), API
- **Design:** [007](../../design/007-autotune.md), "With trim, cut, fades and the rest"
- **Needs:** 007-03, 007-04
- **In parallel with:** 06, 07, 08

## Goal

Notes of a real file are found through JNI, and `MixWriter` writes tuned tracks, for the preview and the export. No screen uses it yet.

## Files

Only these may change, plus the dev log `docs/devlog/007-05.md`.

- Create `bridge/include/muffledduck/bridge/PitchFinder.hpp`, `bridge/src/PitchFinder.cpp`, `bridge/jni/PitchJni.cpp`, `S/tracks/NativePitchEngine.kt`, `tests/bridge/PitchFinderTest.cpp`, `PT/tracks/NativeAutotuneTest.kt`
- Change `bridge/include/muffledduck/bridge/MixWriter.hpp`, `bridge/src/MixWriter.cpp`, `bridge/jni/TrackJni.cpp`, `bridge/CMakeLists.txt`, `S/tracks/NativeTrackEngine.kt`, `tests/bridge/MixWriterTest.cpp`, `tests/CMakeLists.txt`,
  `apps/pc/native/CMakeLists.txt`, `android/app/src/main/cpp/CMakeLists.txt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Break the JNI on purpose to see whether the tests notice ([005-03](../../devlog/005-03.md)). Build with GCC, Clang, and MSVC by a run with `scope=pc-windows`

## Done when

- [ ] Criteria: AC3, AC6, AC7, AC9, AC11, AC12, AC14, AC15 with the real library.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The controller, the screens, wiring in the apps.
