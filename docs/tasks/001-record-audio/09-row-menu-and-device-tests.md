# Task 001-09: Row menu, dialogs and whole-app device test

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-09`
- **ADR:** [0005](../../adr/0005-recording-in-the-app.md), sections "API" and "Tests"
- **Design:** [Names](../../design/001-record-audio.md#names) and [Delete and share](../../design/001-record-audio.md#delete-and-share)
- **Needs:** 001-08

## Goal

Rename, share and delete from the list, and the emulator test of the whole feature.

## Files

Only these may change, plus the dev log `docs/devlog/001-09.md`.

- `android/app/src/main/java/com/muffledduck/app/ui/record/RecordingDialogs.kt`: create
- `android/app/src/main/java/com/muffledduck/app/ui/record/RecordingList.kt`: change
- `android/app/src/main/res/values/strings.xml`: change
- `android/app/src/test/java/com/muffledduck/app/ui/RecordingDialogsTest.kt`: create
- `android/app/src/androidTest/java/com/muffledduck/app/RecordingLifecycleTest.kt`: create
- `scripts/android/emulator-screenshots.sh`: change
- `docs/ARCHITECTURE.md`: change
- `android/app/src/main/java/com/muffledduck/app/record/AndroidFilePlayer.kt`: change
- `android/app/src/androidTest/java/com/muffledduck/app/AndroidFilePlayerTest.kt`: change
- `android/app/src/androidTest/java/com/muffledduck/app/AndroidRecordingSharerTest.kt`: create
- `android/app/src/main/java/com/muffledduck/app/ui/AppShell.kt`: change, tab labels only
- `android/app/src/test/java/com/muffledduck/app/ui/ScreenshotTest.kt`: change

## To do

1. Add the **⋮** menu and the rename and delete dialogs, with the exact texts of the design.
2. Write `RecordingLifecycleTest`: record, rotate, visit every tab, stop; Home during a take; call mode ends a take and refuses a start.
3. Describe recording in `docs/ARCHITECTURE.md`: classes, threads and the file path.
4. From the review of 001-04: `onCompletion` in `AndroidFilePlayer` ignores a player that is playing again. New device tests: losing audio
   focus to a second request pauses playback; the `FileProvider` gives a URI for a file in the recordings folder and refuses one outside it.
5. In CI run 51137263384, `AppLifecycleTest.settingsToolStopsTheMicrophoneAndTunerRestartsIt` failed once: its tap on the Settings tab had no
   effect just after the app opened. `RecordingLifecycleTest` taps many tabs: make it wait until a tap has worked, not only send it.
6. From 001-08: with five tabs, the labels of the bar break in two at font size 1.5 ("Recor-d"). Keep each on one line, readable.
7. Add screenshots of the open menu and of both dialogs, and look at them.
8. From the second review of 001-08: in `RecordingList.kt`, reset `asked` in a `finally`, so that a cancelled scroll does not block the next one.

## Done when

- [ ] AC30 to AC34 (screen part), AC39
- [ ] Unit tests (Robolectric): dialogs across recreation, each name problem, delete confirmation and cancel
- [ ] The emulator tests are written. They run when the Production Manager starts CI by hand after the merge
- [ ] Reviewer approved, dev log written

## Out of scope

New behavior not in the design.
