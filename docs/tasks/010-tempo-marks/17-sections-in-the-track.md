# Task 010-17: Sections in the track

- **Feature branch:** `feature/010-tempo-marks-sections`
- **Task branch:** `task/010-tempo-marks-17`
- **ADR:** [0023](../../adr/0023-sections.md), "Data, edits and Undo", task 9a.1
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Sections"
- **Needs:** slice 7
- **In parallel with:** 010-18

## Goal

A track can have several sections, each with a start and a tempo, and every frame is still heard at one known place.

## Files

Only these may change, plus the dev log `docs/devlog/010-17.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{Track,SpeedMap,Placing}.kt`: change; `S/tracks/Sections.kt`: create
- `PT/tracks/`: tests

## To do

1. Tests first.
2. `Track.sections`, `Section`, and the functions of `Sections.kt` as in the API: `heardSections`, `part`, `sectionAt`, `split`, `joined`, `withTempo`.
3. `SpeedMap` puts a node only where the speed changes: a split, and joining two equal tempos, give the same nodes and the same program, `==`. An evened track with sections keeps both.
4. No gap: only the start of the track is stored; each section is heard where the one before ends, in ticks. Cuts and copies need no code of their own; a section whose start is cut away begins at its first frame left; one cut away whole is not heard.
5. The limits of 70 to 150%, of an evened part (010-11) and of 31 minutes (010-12, 010-16) hold for a track with sections.

## Done when

- [ ] The program before and after a split, and after joining equal tempos, `==`
- [ ] Each section starts where the one before ends, after a tempo, a cut, a copy: `==`, in ticks
- [ ] The affected tests pass, without warnings; no test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Marks that move with starts (010-20), the file (010-19), the screens (010-21).
