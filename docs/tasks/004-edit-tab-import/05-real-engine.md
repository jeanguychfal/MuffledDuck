# Task 004-05: Real engine in both apps

- **Feature branch:** `feature/003-waveform-editing` (shared with 003, as the PO asked)
- **Task branch:** `task/004-edit-tab-import-05`
- **ADR:** [0010](../../adr/0010-edit-tab-import.md), sections API, Tests (`NativeImportTest`)
- **Design:** [004](../../design/004-edit-tab-import.md)
- **Needs:** 004-01, 004-04

## Goal

Both apps import real files through `SoundImport`.

## Files

Only these may change, plus the dev log `docs/devlog/004-05.md`.

- Create `bridge/jni/ImportJni.cpp`, `S/edit/NativeImportEngine.kt`, `PT/edit/NativeImportTest.kt`
- Change `android/app/src/main/cpp/CMakeLists.txt`, `apps/pc/native/CMakeLists.txt`, `A/MuffledDuckApplication.kt`, `P/pc/PcApp.kt`, and for point 3 `S/edit/ImportController.kt`, `PT/edit/ImportControllerTest.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. `ImportJni.cpp` and `NativeImportEngine`, as `EditJni` and `NativeEditEngine` do it.
2. From the review of 004-01: the message of a `WavError` holds the path, so log only the class. Catch `std::exception`: on Windows, a path may throw
   `std::system_error`. A lack of memory is not "Check the free space".
3. From the review of 004-04: `input.close()` in `copy` must survive any exception, not only `IOException`, with a test. Check that closing the native
   session cannot throw, or that a failure there after `Done` is "not saved".
4. Log the rate and the channels of a successful import: `ImportController` does not know them.

## Done when

- [ ] AC14 to AC16, AC18, AC21, AC25, AC28 with the real library
- [ ] `Android APK`, `PC app (Linux)` and `PC app (Windows)` pass (Windows by a manual run with scope `pc-windows`)
- [ ] Reviewer approved, dev log written

## Out of scope

The screen, the pickers.
