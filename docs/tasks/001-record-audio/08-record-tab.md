# Task 001-08: Record tab

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-08`
- **ADR:** [0005](../../adr/0005-recording-in-the-app.md), sections "API" and "Tests"
- **Design:** [Screens](../../design/001-record-audio.md#screens), [States](../../design/001-record-audio.md#states), [Level meter](../../design/001-record-audio.md#level-meter) and [Playback](../../design/001-record-audio.md#playback)
- **Needs:** 001-07

## Goal

The Record tab in portrait and landscape: time, meter, button, list and the playing row.

## Files

Only these may change, plus the dev log `docs/devlog/001-08.md`.

- `android/app/src/main/java/com/muffledduck/app/ui/record/RecordTool.kt`: create
- `android/app/src/main/java/com/muffledduck/app/ui/record/LevelMeter.kt`: create
- `android/app/src/main/java/com/muffledduck/app/ui/record/RecordingList.kt`: create
- `android/app/src/main/java/com/muffledduck/app/ui/ToolRegistry.kt`: change
- `android/app/src/main/res/drawable/ic_tool_record.xml`: create
- `android/app/src/main/res/values/strings.xml`: change
- `android/app/src/test/java/com/muffledduck/app/ui/AppShellTest.kt`: change
- `android/app/src/test/java/com/muffledduck/app/ui/ScreenshotTest.kt`: change
- `android/app/src/test/java/com/muffledduck/app/ui/RecordToolTest.kt`: create
- `android/app/src/main/java/com/muffledduck/app/ui/record/RecordBanner.kt`: change, color of the dot only (review)

## To do

1. Build both layouts and every state of the design. The tab sits between Spectrum and Piano.
2. Use `android.*` only for resources.
3. Add screenshots at the usual sizes, and at 360 × 640 and 640 × 360 dp.
4. From 001-05: `PlaybackController.play()` does not refuse during a take, and would close its microphone. The row must disable it whenever
   `phase` is not `Idle` (AC34), with a test.
5. From the review of 001-07: collect `RecordController.level` only in the meter's own composable, so that 60 updates per second redraw
   nothing else. Add a test that recreates the screen during a take and during playback: same `startCount`, screen still kept on.

## Done when

- [ ] AC1, AC2, AC3, AC20 to AC25, AC34 to AC36, AC42 (screen part)
- [ ] AC37, AC38
- [ ] Unit tests (Robolectric): each state, disabled actions, spoken labels
- [ ] The `Android APK` job passes on the pushed branch. Look at the screenshots if they can be read
- [ ] Reviewer approved, dev log written

## Out of scope

The row menu (**⋮**) and its dialogs: task 09.
