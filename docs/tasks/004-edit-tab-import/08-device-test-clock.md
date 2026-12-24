# 004-08: device tests that redraw on one thread only

- **Feature:** 004-edit-tab-import
- **Depends on:** 004-07
- **Branch:** `task/004-edit-tab-import-08`

## Goal

The final CI run of the pull request failed in `RecordingLifecycleTest`: during a take, a tap on Piano changed nothing. Find the cause, prove whether the app is at
fault, and fix it without repeating taps, skipping a test or loosening a check.

## Files

- `android/app/src/androidTest/java/com/muffledduck/app/DeviceComposeRule.kt` (new)
- The four device tests that use a Compose rule: `AppLifecycleTest`, `EditingTest`, `ImportTest`, `RecordingLifecycleTest`
- `android/app/build.gradle.kts`: `kotlinx-coroutines-test` for the device tests

## Done when

- The cause is shown by a trace, not supposed.
- The same path is measured without the Compose test rule.
- Every device test passes several times in a row, and the full CI passes.
