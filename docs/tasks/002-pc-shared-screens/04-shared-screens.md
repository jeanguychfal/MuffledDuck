# Task 002-04: Shared screens

- **Feature branch:** `feature/002-pc-shared-screens`
- **Task branch:** `task/002-pc-shared-screens-04`
- **ADR:** [0006](../../adr/0006-pc-app-build-and-shared-ui.md), sections "What moves, what changes" (with the traps) and "API of the shared code"
- **Design:** [design](../../design/002-pc-shared-screens.md): "Texts that differ on the PC", "Mouse"; AC1, AC4 to AC6, AC8, AC13
- **Needs:** 002-03

## Goal

All screens live in `shared/` and compile for both; the phone's pixels do not move.

## Files

Only these may change, plus the dev log `docs/devlog/002-04.md`. The short names (`A/`, `S/`, `F/`, `P/`, `PT/`, `AT/`) are explained at the
top of [ADR 0006, Tasks](../../adr/0006-pc-app-build-and-shared-ui.md#tasks).

- Move `A/ui/**` to `S/ui/`. Create `S/ui/{Phrases,ToolIcons,AppPlatform}.kt`
- Create `A/ui/MuffledDuckApp.kt`, and in both `A/` and `P/`: `ui/spectrum/PixelImage.kt`, `ui/piano/PianoKeyboardView.kt`
- Change `A/MuffledDuckApplication.kt`, `A/MainActivity.kt`, `A/PianoView.kt` (its description), `android/app/src/main/res/values/strings.xml`; delete `res/drawable/ic_tool_*.xml`
- Move `AT/ui/TestApp.kt` to `F/ui/`. Change `AT/ui/RecordBannerTest.kt`. Create `AT/ui/PhraseTest.kt`, `PT/ui/{Screens,PianoKeyboard}Test.kt`
- Change `apps/pc/build.gradle.kts` (`ui-test-junit4`)

## To do

1. Turn the strings into `Phrases` and the icons into `ImageVector`s, minding the traps of the ADR.
2. Move `ui/`, add `AppPlatform`, `AppShell`, `PixelImage` and `PianoKeyboardView` as in the ADR.
3. PC keyboard drawing: a small Compose canvas on `PianoLayout`, `HeldNotes` and `PianoStyle`.
4. Screen tests of the PC with the shared fakes: each tab opens, its main controls are displayed, screenshots printed in the log at the three sizes.

## Done when

- [ ] AC1: no line of `screenshots.sha256` changes
- [ ] AC5, AC6, AC8 (screens part), AC13
- [ ] AC2, AC4: only `RecordBannerTest` changes, as the ADR allows, and imports
- [ ] `Android APK` and `pc-linux` pass; you looked at the PC screenshots and describe them in the dev log
- [ ] Reviewer approved, dev log written

## Out of scope

The PC window, `PcTexts`, the real engine.
