# Task 004-02: Six tabs in the shell

- **Feature branch:** `feature/003-waveform-editing` (shared with 003, as the PO asked)
- **Task branch:** `task/004-edit-tab-import-02`
- **ADR:** [0010](../../adr/0010-edit-tab-import.md), sections "Six tabs" and "Edit in the menu of the Record tab" (changing tab only), API (`LocalOpenTool`), Tests
- **Design:** [004](../../design/004-edit-tab-import.md)
- **Needs:** nothing

## Goal

The bar and the rail can hold six tabs on a small phone, and a tool can ask to go to another tab.

## Files

Only these may change, plus the dev log `docs/devlog/004-02.md`.

- Create `S/ui/RailMetrics.kt` (pure function), `PT/RailMetricsTest.kt`, `PT/ui/SixTabsTest.kt`
- Change `S/ui/{AppShell,Tool}.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. The height of the rail items by a pure function, the smallest size of the names of the bar.
2. `LocalOpenTool`, given by `AppShell`: it sets the needs of the new tab at once.

## Done when

- [ ] AC2 and AC3, with stand-in tools
- [ ] No phone screenshot hash changes: five tabs look exactly as before
- [ ] Reviewer approved, dev log written

## Out of scope

The Edit tab itself: the app still has five.
