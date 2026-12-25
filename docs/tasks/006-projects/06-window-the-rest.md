# Task 006-06: The window: Save this sound, damaged project, waiting work

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-06`
- **ADR:** [0015](../../adr/0015-project-folders.md), "Save this sound", "A project that is not whole", "The sounds of a damaged project", "The safety copy" (at the start), API
- **Design:** [006](../../design/006-projects.md), "The safety copy", "Save this sound", the error table
- **Needs:** 006-05, 006-07
- **In parallel with:** none

## Goal

The rest of the controller, and the list of projects wired to it.

## Files

Only these may change, plus the dev log `docs/devlog/006-06.md`.

- Change `S/tracks/{TracksController,TracksState,ProjectSession,ProjectFiles,ProjectWork}.kt`, `S/ui/tracks/*.kt` (only what the new cases need to compile), `S/record/RecordController.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt`, and their tests; `PT/projects/NativeProjectsTest.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. Replace and copy: Undo, other tracks with the same sound, too loud, no space, a sound that is gone.
2. Continue and Discard, and each way of opening something else while work waits. **Discard** before opening something is asked, never silent.
3. Damaged: 8 tracks at most, the others in the picker, the first save copies all; the damaged folder stays the same.
4. Real library, AC17: equal at 0 dB and the mix's rate, else 4 steps of 24 bits at most, same length.

## To do

1. As in the ADR, and "For the next tasks", 06, of [006-05](../../devlog/006-05.md).
2. Until this task, a window opened while older work waits has no safety copy. Nothing may open then without an answer, and after the answer the safety copy follows again.
3. The recordings and projects that waiting work names stay locked until it is answered, and after **Continue** as the window needs them.
4. Work from **Continue** is never "nothing to lose" before it is saved or given up, even with one unchanged track.

## Done when

- [ ] AC13, AC14, AC17 to AC20, AC25, for the controller
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

Drawing (08, 09).
