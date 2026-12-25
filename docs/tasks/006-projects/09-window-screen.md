# Task 006-09: The window's bar, second line, dialogs and picker

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-09`
- **ADR:** [0015](../../adr/0015-project-folders.md), "API" (`TracksState`)
- **Design:** [006](../../design/006-projects.md), "The window", "Dialogs", "Save", "Save this sound", "New texts"
- **Needs:** 006-06
- **In parallel with:** 08

## Goal

**Save** and **⋮** in the bar, the project's name and its changes on the second line, and the dialogs.

## Files

Only these may change, plus the dev log `docs/devlog/006-09.md`.

- Change `S/ui/tracks/{TracksScreen,TrackDialogs,TrackPicker}.kt`, `PT/ui/{TracksScreen,TrackPicker}Test.kt`, and the tests of 005 that look for **Export** in the bar
- Create `S/ui/tracks/SaveDialogs.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. At 360 dp and normal text the bar is on one line, and the large view keeps its height (AC9). With large text, nothing is cut off.
2. The order of the second line; **Save** enabled exactly when the design says; *Save this sound* with Replace disabled and its reason; the picker with two headings.
3. Rotation, the keyboard open, spoken labels.

## To do

1. As drawn. `TrackPanel.kt` does not change: the PO chose to leave the edit tools as they are.
2. Look at your own pictures of each state before the review.
3. "For the next tasks", 09, of [006-05](../../devlog/006-05.md) and [006-06](../../devlog/006-06.md). The message of a missing sound after **Save** then close is done (006-06, 006-08).
4. Look also at large text in landscape (lesson of 006-08).

## Done when

- [ ] AC6, AC7, AC9, AC11, AC18, AC20, AC21, AC30, for this screen
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

The first screen (08), the screenshots kept in CI (10).
