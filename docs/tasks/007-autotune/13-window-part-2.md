# Task 007-13: The window with notes

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-13`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), Screens
- **Design:** [007](../../design/007-autotune.md), "Notes (part 2)", "States"
- **Needs:** 007-11, 007-12
- **In parallel with:** none

## Goal

While Autotune is open, the notes replace the waveform, and the panel corrects the chosen ones.

## Files

Only these may change, plus the dev log `docs/devlog/007-13.md`.

- Change `S/ui/tracks/{TracksScreen,TrackPanel,AutotunePanel}.kt`, `PT/ui/{AutotunePanel,TracksScreen}Test.kt`, `AT/ui/{Autotune,Screenshot}Test.kt`, `android/app/src/test/screenshots.sha256`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Tests: the four cases of the [table](../../adr/0014-autotune-in-the-app.md#part-2-the-bars), with and without a selection; the name of the chosen note is shown on a track with few clear notes, and after an export
- Look at the pictures yourself before the review, in both sizes.

From the review of 007-08:

- `S/ui/tracks/KeyDialog.kt` and `PT/ui/KeyDialogTest.kt` may also change, for this only: `saveKey` loses its default.
- A test or a picture of the filled **Autotune** button with the panel closed.

From the reviews of 007-12:

- `TrackNotes` is fed straight from the state of the controller, with no copy or delay between: it gives a drag up when the
  selection is not one of its own. Test, in the window, a long sideways drag with many steps, and a drag of a note to its release.
- Design (6909dec): the name between **−** and **+** is read aloud each time it changes.

## Done when

- [ ] Criteria: AC23, AC25, AC30 to AC32.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Whole-app tests, documentation.
