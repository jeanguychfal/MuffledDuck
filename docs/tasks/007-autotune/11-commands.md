# Task 007-11: Commands of part 2

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-11`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), "What happens" (the part 2 rows)
- **Design:** [007](../../design/007-autotune.md), "Notes (part 2)"
- **Needs:** 007-10
- **In parallel with:** 12

## Goal

The controller moves the chosen notes, leaves them as the original, or gives them back to the automatic correction.

## Files

Only these may change, plus the dev log `docs/devlog/007-11.md`.

- Change `S/tracks/TracksController.kt`, `PT/tracks/{AutotuneController,NativeAutotune}Test.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- With the switch off, no autotune, or during a search, the three commands change nothing and make no step

## Done when

- [ ] Criteria: AC24, AC27 to AC30.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The drawing.
