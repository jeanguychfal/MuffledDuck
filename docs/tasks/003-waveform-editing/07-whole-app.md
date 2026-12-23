# Task 003-07: Whole app and documentation

- **Feature branch:** `feature/003-waveform-editing`
- **Task branch:** `task/003-waveform-editing-07`
- **ADR:** [0009](../../adr/0009-editor-in-the-app.md), section Tests
- **Design:** AC3, AC7, AC23, AC26, AC32 of the [design](../../design/003-waveform-editing.md)
- **Needs:** 003-04, 003-06

## Goal

The finished feature is tested in both apps with the real library, and documented.

## Files

Only these may change, plus the dev log `docs/devlog/003-07.md`.

- Create `AD/EditingTest.kt`, `PT/pc/PcEditingTest.kt` (real library: record the test tone, edit, play without speakers, save, close)
- Change `AD/AndroidFilePlayerTest.kt`, `PT/pc/PcWindowTest.kt` (resize), `docs/ARCHITECTURE.md`, `docs/ENGINEERING.md` (list of namespaces), `docs/TESTING_ON_PC.md`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. `EditingTest` on the emulator, `PcEditingTest` with the real library.
2. Resize of the PC window with an open editor.
3. `docs/ARCHITECTURE.md` (library, classes, threads) and `docs/TESTING_ON_PC.md` (checks by hand for the phone and the PC).
4. A full manual run: `gh workflow run ci.yml --ref <task branch>`.

## Done when

- [ ] Every job of the full run passes, the emulator and Windows included
- [ ] The checks by hand cover AC3, AC13, AC14, AC15, AC22 and AC25
- [ ] Reviewer approved, dev log written

## Out of scope

New behavior.
