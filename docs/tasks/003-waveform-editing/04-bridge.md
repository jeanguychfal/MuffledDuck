# Task 003-04: Bridge and JNI: both apps get the real engine

- **Feature branch:** `feature/003-waveform-editing`
- **Task branch:** `task/003-waveform-editing-04`
- **ADR:** [0008](../../adr/0008-edit-library.md), `bridge` rows; [0009](../../adr/0009-editor-in-the-app.md), Tests and In the container
- **Design:** AC3, AC4, AC16, AC17, AC22, AC24, AC27, AC29, AC30 of the [design](../../design/003-waveform-editing.md)
- **Needs:** 003-02, 003-03

## Goal

The Kotlin editor works on real files, through the C++ edit library, on the phone and on the PC.

## Files

Only these may change, plus the dev log `docs/devlog/003-04.md`.

- Create `bridge/include/muffledduck/bridge/EditHost.hpp`, `bridge/src/EditHost.cpp`, `bridge/jni/{EditJni.cpp,JniSupport.hpp}`, `S/edit/NativeEditEngine.kt`, `tests/bridge/EditHostTest.cpp`,
  `PT/edit/NativeEditingTest.kt`
- Change `bridge/CMakeLists.txt`, `bridge/jni/JniBridge.cpp`, `apps/pc/native/{CMakeLists.txt,PcJni.cpp}`, `android/app/src/main/cpp/CMakeLists.txt`, `tests/CMakeLists.txt`,
  `A/MuffledDuckApplication.kt`, `P/pc/PcApp.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. `bridge::EditHost`, then `EditJni.cpp` (no logic) and `JniSupport.hpp` (the helpers now copied in two files).
2. `NativeEditEngine`, passed to `createRecordController` by both apps, with the preview file.
3. Link the phone's JNI library with stubs (dev log 002-05), and say in the log what was not checked.

## Done when

- [ ] The `bridge` row of ADR 0008's test table
- [ ] `NativeEditingTest`: the row "The same, with the real library" of ADR 0009, run in the container
- [ ] No path or name in any log line
- [ ] The `Android APK` job passes
- [ ] Reviewer approved, dev log written

## Out of scope

Screens.
