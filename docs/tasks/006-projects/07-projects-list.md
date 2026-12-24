# Task 006-07: The controller of the list of projects

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-07`
- **ADR:** [0013](../../adr/0013-project-folders.md), API (`ProjectsController`), "The safety copy" (at the start)
- **Design:** [006](../../design/006-projects.md), "The Edit tab with nothing open", "Sounds that no track uses", "Rename, delete, share"
- **Needs:** 006-02, 006-03
- **In parallel with:** 05

## Goal

The state of the list, and its Rename, Delete and Remove unused sounds, on the right threads.

## Files

Only these may change, plus the dev log `docs/devlog/006-07.md`.

- Create `S/projects/ProjectsController.kt`, `PT/projects/ProjectsControllerTest.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. Each action, its failure, and its refusal while the project is locked by waiting work, while a take runs, or while something else is being saved.
2. The order (last saved first), sizes, a damaged or newer project.

## To do

1. As in the ADR.

## Done when

- [ ] AC14, AC22, AC23, AC26, AC28, for the list
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

Wiring (06), drawing (08).
