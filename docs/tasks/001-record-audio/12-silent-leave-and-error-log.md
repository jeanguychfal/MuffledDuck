# Task 001-12: No notice after leaving the app, and a log line for every handled error

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-12`
- **ADR:** [0005](../../adr/0005-recording-in-the-app.md), "A take" and "Error log"
- **Design:** [001-record-audio](../../design/001-record-audio.md), AC45
- **Needs:** 001-09

## Goal

Two decisions of the Product Owner, 2026-12-22:

1. Leaving the app stays silent on return, even when the end of the take could not be saved.
2. "Error handling should log something though, so that one can investigate."

## Files

Only these may change, plus the dev log `docs/devlog/001-12.md`. Under `android/app/src/main`:

- `java/com/muffledduck/app/record/RecordController.kt`, `RecordingStore.kt`, `AndroidFilePlayer.kt`: change
- `java/com/muffledduck/app/MuffledDuckApplication.kt`: change
- `cpp/JniBridge.cpp`, `cpp/TunerHost.cpp`: change

Tests: `RecordControllerTest.kt`, `RecordingStoreTest.kt`, `AndroidFilePlayerTest.kt`, `AppLifecycleTest.kt` (item 8), `AndroidRecordingSharerTest.kt` (item 9), and any test that builds a `RecordingStore`
with a trailing lambda (it would now bind to `log`: write `durationMs = { ... }`).

## To do

1. `RecordController.notice()`: null first if the user left the app.
2. `RecordController`: carry the reason of an end or a refusal to `save()`, which writes one line per take.
3. `RecordingStore`: `log` as the last parameter, and the lines of the ADR table. Log a delete or discard only if the file is still there
   afterwards, and `mkdirs` only if the folder is still missing.
4. `AndroidFilePlayer`: log open exceptions, `onError` codes and refused focus.
5. `MuffledDuckApplication`: give the same `log` to all, through `createRecordController`.
6. `orFallback`: take the name of the call, and log it with the exception. `wavDurationMs`: log the `WavError`.
7. No recording name or path in any line: replace paths in exception messages by `<file>`.
8. `AppLifecycleTest` has failed twice (two different tests) because the first tap after the launch had no effect. Wait for the window
   focus and for what each tap changes, as `RecordingLifecycleTest` does. Find out whether only the test is at fault: if the app itself can
   lose a tap, report it and do not hide it. No check may be weakened.
9. From the second review of 001-09: `AndroidRecordingSharerTest.kt:58` gives its file a name that no user recording can have.

Tests: `aFailedLastWriteGivesTheNoticeAfterStopAndAfterLeaving` changes to "after Stop only", because the Product Owner changed the
behavior; one line per reason of an end or a refusal; each failure and recovery of the store; no line contains a recording's name; on the
emulator, a damaged file writes a line without its name.

## Done when

- [ ] A test shows no notice when the user left the app and the last write failed; the failure is in the log
- [ ] Every handled error of this feature writes a log line, and tests cover the lines written by portable Kotlin code
- [ ] No log call on the audio thread
- [ ] CI passes on the task branch, reviewer approved, dev log written

## Out of scope

Sending logs anywhere, a log file, a log screen.
