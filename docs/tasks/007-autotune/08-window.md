# Task 007-08: The window with Autotune

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-08`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), Screens
- **Design:** [007](../../design/007-autotune.md), "Screens" (part 1), "States"
- **Needs:** 007-06, 007-07
- **In parallel with:** 05

## Goal

Autotune is reached from the panel of the tracks window, in portrait, landscape and on the PC, with its panel, its messages and its label in the lane.

## Files

Only these may change, plus the dev log `docs/devlog/007-08.md`.

- Create `S/ui/tracks/AutotunePanel.kt`, `PT/ui/AutotunePanelTest.kt`, `AT/ui/AutotuneTest.kt`
- Change `S/ui/tracks/{TracksScreen,TrackPanel,TrackLanes}.kt`, `S/ui/AppShell.kt` (screen on), `S/ui/record/RecordingList.kt` (`canEdit` also follows `finding`), `PT/ui/{TracksScreen,TrackLanes}Test.kt`,
  `AT/ui/{Tracks,Screenshot}Test.kt`, `android/app/src/test/screenshots.sha256`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Look at every picture that changes: only the panel may differ in the existing ones
- Tests: the order of the second line, each case against the next one; "Few clear notes" comes after the selection
- Look at the pictures yourself before the review, in both sizes.

From the reviews of 007-06 and 007-07:

- `S/ui/tracks/KeyDialog.kt` and `PT/ui/KeyDialogTest.kt` may also change, for this only: `.mod(12)` instead of `%` for the written key; a test that the phone's back closes the dialog without a choice.
- Test the phrases with arguments that the dialog did not use: strength, finding, the spoken labels.
- `RecordingList.kt`: the `remember` of `canEdit` must have `finding` among its keys, or the menu does not follow the search.

Feature 006 is built in another session and changes `TracksScreen.kt`, `AppShell.kt` and `RecordingList.kt` too: keep the changes local, move and reformat nothing.

## Done when

- [ ] Criteria: AC1, AC2, AC10, AC17 to AC21.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The real engine in the apps, notes drawn, documentation.
