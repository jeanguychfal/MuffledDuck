# Task 006-08: First screen of the Edit tab

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-08`
- **ADR:** [0015](../../adr/0015-project-folders.md), "API" (`ProjectsController`), "Changes not saved, and waiting" (questions drawn without a window)
- **Design:** [006](../../design/006-projects.md), "The Edit tab with nothing open", "Landscape", ⋮ of a project, "The safety copy", "Rename, delete, share", "States"
- **Needs:** 006-06
- **In parallel with:** 09

## Goal

The projects above the recordings, the unsaved work first, and the menu of a project with its dialogs.

## Files

Only these may change, plus the dev log `docs/devlog/006-08.md`.

- Change `S/ui/edit/{EditHome,EditTool}.kt`, `S/ui/record/{RecordingDialogs,RecordingList}.kt`, `PT/ui/EditTabTest.kt`
- Create `S/ui/edit/{ProjectRows,ProjectDialogs}.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. Without a project or unsaved work, the screen is that of today.
2. Three projects then **Show all**; each menu item and its dialog; disabled items say why; a rotation keeps the name being typed; spoken labels.
3. The four edit tools and the panel do not change.

## To do

1. As drawn in the design, at 360 dp, in landscape and in a wide window. Look at your own pictures of each state before the review.
2. "For the next tasks", 08, of [006-05](../../devlog/006-05.md), [006-06](../../devlog/006-06.md) and [006-07](../../devlog/006-07.md): the questions with no window open, the messages kept after a close, `NotChanged`, `changing`, `takenNames`.

## Done when

- [ ] AC1, AC14, AC22, AC23, AC26, AC30, for this screen
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

The window (09), the apps' folders and the screenshots kept in CI (10).
