# Task 005-05: Screens

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-05`
- **ADR:** [0011](../../adr/0011-mix.md), sections "Screens", [screenshot hashes of 0009](../../adr/0009-editor-in-the-app.md#screenshot-hashes)
- **Design:** [005](../../design/005-mix.md)
- **Needs:** 005-04

## Goal

The **Mix sounds** button, the list to choose from, the mix in both layouts, the menu note of the Record tab, screenshots and hashes.

## Files

Only these may change, plus the dev log `docs/devlog/005-05.md`.

- Create `S/ui/mix/MixScreen.kt`, `PT/ui/MixScreenTest.kt`, `AT/ui/MixTest.kt`
- Change `S/ui/AppShell.kt`, `S/ui/edit/{EditTool,EditHome}.kt`, `S/ui/record/RecordingList.kt`, `AT/ui/{ScreenshotTest,EditTabTest,RecordingDialogsTest}.kt`, `PT/ui/EditTabTest.kt`, `android/app/src/test/screenshots.sha256`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

1. The button and the switch between editor, mix and first screen in `EditTool`.
2. `MixScreen`, portrait and landscape.
3. Note "Used in the mix" in the menu.
4. Screenshots. Exactly 12 existing hashes may change (AC1): if another does, fix the change, not the hash. Look at the new pictures yourself.

## Done when

- [ ] AC1 to AC5, AC16, AC18, AC21 to AC23, AC27 to AC29
- [ ] The tests that the ADR lists for this part pass
- [ ] Reviewer approved, dev log written

## Out of scope

Tests with the real library.
