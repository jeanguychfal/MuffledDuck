# Task 005-06: Whole app and documentation

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-06`
- **ADR:** [0011](../../adr/0011-mix.md), sections Tests, Consequences
- **Design:** [005](../../design/005-mix.md)
- **Needs:** 005-03, 005-05

## Goal

Whole-app tests on the PC and the emulator with the real library, the documentation, and the checks by hand.

## Files

Only these may change, plus the dev log `docs/devlog/005-06.md`.

- Create `PT/pc/PcMixTest.kt`, `AD/MixTest.kt`
- Change `docs/ARCHITECTURE.md`, `docs/ENGINEERING.md`, `docs/TESTING_ON_PC.md`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

1. PC: add, move, play, save, a take in between, close during a save.
2. Emulator: use `deviceComposeRule()` ([dev log 004-08](../../devlog/004-08.md)).
3. Documentation: the `mix/` library and namespace; checks by hand on the phone and the PC, with AC15, AC16 and AC30.
4. A full manual run of CI on the task branch, green.

## Done when

- [ ] AC5, AC13, AC17, AC19 to AC21, in the whole app
- [ ] The tests that the ADR lists for this part pass
- [ ] Reviewer approved, dev log written

## Out of scope

New behavior.
