# Task 005-04: Lanes and texts

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-04`
- **ADR:** [0011](../../adr/0011-mix.md), sections "Time", "Screens"
- **Design:** [005](../../design/005-mix.md)
- **Needs:** 005-02

## Goal

The lanes: shapes, drag, snapping, moving line, screen reader. And all the new texts of the feature, those of task 05 included.

## Files

Only these may change, plus the dev log `docs/devlog/005-04.md`.

- Create `S/ui/mix/MixLanes.kt`, `PT/ui/MixLanesTest.kt`
- Change `S/ui/Phrases.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

1. The texts of the design, "New texts" and "Spoken labels".
2. `MixLanes`. A drag only translates a shape computed once.

## Done when

- [ ] AC6, AC7, AC29, AC30
- [ ] The tests that the ADR lists for this part pass
- [ ] Reviewer approved, dev log written

## Out of scope

The rest of the mix screen.
