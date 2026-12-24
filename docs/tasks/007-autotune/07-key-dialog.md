# Task 007-07: Key dialog and texts

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-07`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), Screens
- **Design:** [007](../../design/007-autotune.md), "The key", "New texts", "Spoken labels"
- **Needs:** 007-04
- **In parallel with:** 03, 05, 06

## Goal

The dialog that chooses the key, not yet reachable, and every text of part 1.

## Files

Only these may change, plus the dev log `docs/devlog/007-07.md`.

- Create `S/ui/tracks/KeyDialog.kt`, `PT/ui/KeyDialogTest.kt`
- Change `S/ui/Phrases.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- The rows of the ADR's Tests that concern these files.

## Done when

- [ ] Criteria: AC10, AC21.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Showing it from the window, texts of part 2.
