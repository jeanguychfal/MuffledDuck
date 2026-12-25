# Task 007-09: Part 1 complete in both apps

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-09`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), Tests; [0013](../../adr/0013-autotune-sound.md), "What is not proven"
- **Design:** [007](../../design/007-autotune.md), "Main path" (part 1)
- **Needs:** 007-05, 007-08
- **In parallel with:** none

## Goal

Automatic autotune works in the phone and PC apps with the real engine, is tested as a whole and documented.

## Files

Only these may change, plus the dev log `docs/devlog/007-09.md`.

- Change `A/MuffledDuckApplication.kt`, `P/pc/{PcApp,PcLoop}.kt`, `PT/pc/{PcTracks,PcLoop}Test.kt`, `AD/TracksTest.kt`, `docs/ARCHITECTURE.md`, `docs/ENGINEERING.md` (the namespace), `docs/TESTING_ON_PC.md` (the checks of AC22)

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Whole app, real library: a melody opened, tuned, played, cut, undone, exported; a take during a search; closing during a search

**AC22 grew after this file was written:** the checks by hand in `docs/TESTING_ON_PC.md` include held notes sung on a, e, i, o and u, low and high (see the design).

## Done when

- [ ] Criteria: AC14, AC15, AC17; prepares AC22.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] A full manual run of CI on the task branch is green, emulator and Windows included
- [ ] Reviewer approved, dev log written

## Out of scope

Part 2.
