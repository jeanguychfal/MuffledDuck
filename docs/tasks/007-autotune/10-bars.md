# Task 007-10: Notes as bars, in Kotlin

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-10`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), "Part 2: the bars", API
- **Design:** [007](../../design/007-autotune.md), "Notes (part 2)"
- **Needs:** 007-09
- **In parallel with:** none

## Goal

Pure functions tell which notes are drawn, where, which are chosen, and what a move by hand does to the data.

## Files

Only these may change, plus the dev log `docs/devlog/007-10.md`.

- Create `S/tracks/{EditedTime,NoteBars}.kt`, `PT/tracks/{EditedTime,NoteBars}Test.kt`
- Change `S/tracks/TracksState.kt`, `PT/tracks/TracksStateTest.kt`: `notesShown`, `notesCanChange`, in every case of the [table](../../adr/0014-autotune-in-the-app.md#part-2-the-bars)

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Tests: pieces against the lengths and samples of `FakeTrackEngine` for ten mixed edits; a note cut in two, removed, trimmed; the limit of several notes
- The limit of a correction by hand, `round(played)` - 5 to + 5, has no function and no test before this task (review of 007-04): `NoteBars.moved` holds it.

**From the review of 007-09, to do first:** `TracksStateTest`, the "map of another file" case: give that map the rate and length
of the track (`recordedFrames = 48_000`), so that only its file makes it another one. The test file is added to the list above.

## Done when

- [ ] Criteria: AC23, AC25, AC26 (the limit), AC29.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The controller, the drawing.
