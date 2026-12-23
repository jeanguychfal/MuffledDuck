# Task 002-07: PC window with Tuner, Spectrum, Piano and Settings

- **Feature branch:** `feature/002-pc-shared-screens`
- **Task branch:** `task/002-pc-shared-screens-07`
- **ADR:** [0006](../../adr/0006-pc-app-build-and-shared-ui.md), section "Resizing the PC window"; [0007](../../adr/0007-pc-audio-and-adapters.md), sections "Microphone lost or changed", "PC adapters" and "Tests"
- **Design:** [design](../../design/002-pc-shared-screens.md): "Screens", "Texts that differ on the PC", "Microphone", "Settings", "Errors"
- **Needs:** 002-04, 002-06

## Goal

The real PC app opens, listens and shows the phone's screens.

## Files

Only these may change, plus the dev log `docs/devlog/002-07.md`. The short names (`A/`, `S/`, `F/`, `P/`, `PT/`, `AT/`) are explained at the
top of [ADR 0006, Tasks](../../adr/0006-pc-app-build-and-shared-ui.md#tasks).

- Create `P/pc/{Main,PcOptions,PcApp,PcWindow,KeepStateAcrossLayouts,PcTexts,PcLoop,FileSettingsStore,LogFile,Report}.kt`,
  `PT/pc/{PcOptions,PcWindow,PcTexts,PcLoop,FileSettingsStore,LogFile}Test.kt`
- Change `S/audio/AudioController.kt`, `S/ui/AppShell.kt`, `AT/audio/AudioControllerTest.kt`, `apps/pc/build.gradle.kts`, `.github/workflows/ci.yml` (`--report` with the tone); delete `spike/`

## To do

1. Write the window, the wiring, the loop, the settings file, the log and the PC texts.
2. Add `checkInput` and `retryInput` to `AudioController`, and **Try again** to the banner. The phone never shows it.
3. Add the command line and `--report`; `pc-windows` uses it with the 440 Hz tone. The size limits still fail the job; the frame times are printed but do not (ADR 0006, "Result").
4. Delete `spike/`.
5. Tests asked by the review of 002-04, in `PT/ui/ScreensTest.kt` and a new `PT/ui/PixelImageTest.kt`: the PC's `tooLoud` text is shown; "Try again" is absent without
   `onRetryMicrophone`; the PC `PixelImage` keeps colors and partial alpha.

## Done when

- [ ] AC7, AC8, AC9, AC14, AC17 (window part), AC27, AC28, AC36
- [ ] AC1: no line of `screenshots.sha256` changes
- [ ] `Android APK`, `pc-linux` and `pc-windows` pass; the report's picture was looked at
- [ ] Reviewer approved, dev log written

## Out of scope

Playing, **Show in folder**, closing during a take, sleep, second copy.
