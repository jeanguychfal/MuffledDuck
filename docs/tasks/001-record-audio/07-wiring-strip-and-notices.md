# Task 001-07: Wiring, recording strip, notices and screen on

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-07`
- **ADR:** [0005](../../adr/0005-recording-in-the-app.md), sections "A take", "Screen on and sharing" and "API"
- **Design:** [Another tab while recording](../../design/001-record-audio.md#another-tab-while-recording) and [Recording](../../design/001-record-audio.md#recording)
- **Needs:** 001-04, 001-06

## Goal

The app creates the recording classes, and every tab shows the recording strip and the notices.

## Files

Only these may change, plus the dev log `docs/devlog/001-07.md`.

- `android/app/src/main/java/com/muffledduck/app/MuffledDuckApplication.kt`: change
- `android/app/src/main/java/com/muffledduck/app/MainActivity.kt`: change
- `android/app/src/main/java/com/muffledduck/app/ui/AppShell.kt`: change
- `android/app/src/main/java/com/muffledduck/app/ui/Tool.kt`: change
- `android/app/src/main/java/com/muffledduck/app/ui/settings/SettingsTool.kt`: change
- `android/app/src/main/java/com/muffledduck/app/ui/record/RecordBanner.kt`: create
- `android/app/src/main/res/values/strings.xml`: change
- `android/app/src/test/java/com/muffledduck/app/ui/TestApp.kt`: change
- `android/app/src/test/java/com/muffledduck/app/ui/RecordBannerTest.kt`: create

## To do

1. Create the controllers once in the application, on the same `audio-control` dispatcher. Call `RecordController.setForeground(false)` before the one of `AudioController`.
2. Show the strip on the other tabs and the notices on any tab, with the exact texts of the design.
3. Add `onKeepScreenOn`, the banner text "Recording needs the microphone.", and disable the Input choice during a take.
4. From 001-06: call `RecordController.pollOnce` once per display frame off the UI thread, like `AudioController.pollOnce` (the class has no
   loop of its own), and `start()` once, at app start.

## Done when

- [ ] AC7 (strip), AC8 (Input disabled), AC9, AC27 (screen on), AC22 (banner), AC41 and AC45 (texts)
- [ ] Unit tests (Robolectric): strip, its **Stop**, both notices, Input disabled, `onKeepScreenOn`
- [ ] The `Android APK` job passes on the pushed branch
- [ ] Reviewer approved, dev log written

## Out of scope

The Record tab itself: the strip is tested with the fakes.
