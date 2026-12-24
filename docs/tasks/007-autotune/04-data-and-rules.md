# Task 007-04: Data and rules in Kotlin

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-04`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), "The data", "The rules (`NoteRules`)", API
- **Design:** [007](../../design/007-autotune.md), "The two controls"
- **Needs:** none
- **In parallel with:** 01, 02, 03

## Goal

The autotune of a track is plain data, and pure functions turn it into one move for each note. The history knows a switch. Nothing is drawn, and the app does not change.

## Files

Only these may change, plus the dev log `docs/devlog/007-04.md`.

- Create `S/tracks/{Autotune,NoteRules,PitchEngine}.kt`, `PT/tracks/NoteRulesTest.kt`
- Change `S/tracks/{Track,TrackEngine,Program,TrackHistory,TrackPlayer}.kt`, `PT/tracks/{Program,TrackHistory,TrackPlayer}Test.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- `PitchEngine.kt` also has `NoPitchEngine`, which refuses everything

## Done when

- [ ] Criteria: AC4, AC6 (0%), AC9, AC12, AC13 (history).
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The controller, the search, the screens.
