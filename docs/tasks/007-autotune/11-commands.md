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

- Change `S/tracks/{TracksController,NoteBars}.kt`, `PT/tracks/{AutotuneController,NativeAutotune,NoteBars}Test.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- First, `NoteBars.original` and `NoteBars.automatic` (signatures in the ADR, API). They share with `moved` the frame of a fix and the removal of a note's older fixes: move that out of `moved` into private functions, do not copy it. What `moved` does must not change
- Null when nothing changes: all the notes already original; no note with a fix. The controller then makes no step
- AC29 with the real library also checks `EditedTime.pieces`: after a *Trim* and a *Cut*, without autotune, the samples are those of the pieces, further than 5 ms from each joint (the library blends there)
- With the switch off, no autotune, or during a search, the three commands change nothing and make no step

**From the review of 007-10, to do first:** `NoteBarsTest`, a note whose marks are not whole numbers (one mark at 10.7): the fix
made by `moved` is found again. `toLong()` in place of `roundToLong()` must fail it.

## Done when

- [ ] Criteria: AC24, AC27 to AC30.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The drawing.
