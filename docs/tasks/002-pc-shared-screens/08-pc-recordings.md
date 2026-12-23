# Task 002-08: PC recordings

- **Feature branch:** `feature/002-pc-shared-screens`
- **Task branch:** `task/002-pc-shared-screens-08`
- **ADR:** [0007](../../adr/0007-pc-audio-and-adapters.md), sections "PC adapters" (player, folder, sharer, `Closing`, `SingleInstance`, sleep) and "Tests"
- **Design:** [design](../../design/002-pc-shared-screens.md): "The window and the take", "Speakers", "Recordings on the disk", "Two copies"
- **Needs:** 002-07

## Goal

The Record tab works fully on the PC, and closing the window never loses a take.

## Files

Only these may change, plus the dev log `docs/devlog/002-08.md`. The short names (`A/`, `S/`, `F/`, `P/`, `PT/`, `AT/`) are explained at the
top of [ADR 0006, Tasks](../../adr/0006-pc-app-build-and-shared-ui.md#tasks).

- Create `P/pc/{PcFilePlayer,FolderSharer,PcFolders,Closing,SingleInstance}.kt`, `PT/pc/{PcFilePlayer,FolderSharer,PcFolders,Closing,SingleInstance,PcRecording}Test.kt`
- Change `P/pc/{Main,PcApp,PcWindow,PcLoop,PcOptions,Report}.kt`, `PT/pc/PcLoopTest.kt`, `S/record/RecordController.kt`, `AT/record/RecordControllerTest.kt`

## To do

1. Write the player, the folders, **Show in folder**, keep awake, sleep, `Closing` and `SingleInstance`.
2. Add `interrupt()` to `RecordController`. The phone never calls it.
3. Test closing with a take, without one, while starting, with a blocked engine, and twice.
4. Clips, from the review of 002-06: close the clip when playback ends or pauses for long, because an open output keeps the PC awake; at the end, seek to 0 before
   playing again, not after; calls on one clip never overlap.
5. From the review of 002-07: tests for a resize during a take (`PcWindowTest.kt`), for a lost and returned input while a take holds the microphone, and for a check
   queued when the input is closed (`AudioControllerTest.kt`). If the native library cannot be loaded, or an exception is caught nowhere, a line goes to the log
   (`Main.kt`, `PcOptions.kt`). These files are added to the task.

## Done when

- [ ] AC15, AC17 to AC20, AC22 (reaction), AC23, AC25, AC26, AC29, AC30 (reaction), AC35, AC36, AC38
- [ ] AC1: no line of `screenshots.sha256` changes
- [ ] `Android APK`, `pc-linux` and `pc-windows` pass
- [ ] Reviewer approved, dev log written

## Out of scope

Release, icon.
