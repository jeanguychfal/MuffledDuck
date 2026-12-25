# Task 006-05: The window: save, Save as, open, leave

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-05`
- **ADR:** [0015](../../adr/0015-project-folders.md), "Saving", "Changes not saved, and waiting", API (`TracksState.kt`, `TracksController.kt`)
- **Design:** [006](../../design/006-projects.md), "When a project begins", "Save", "Closing and opening something else", the error table
- **Needs:** 006-02, 006-03, 006-04
- **In parallel with:** 07

## Goal

The controller saves the window as a project, opens one, knows what would be lost, and asks the right questions. The safety copy follows each change.

## Files

Only these may change, plus the dev log `docs/devlog/006-05.md`.

- Change `S/tracks/{TracksController,TracksState}.kt`, `S/record/RecordController.kt`, `S/RecordWiring.kt`, `S/ui/Phrases.kt` (all the texts of 006), `S/ui/tracks/{TrackDialogs,TracksScreen}.kt` (only what the new cases need to compile), `F/fakes/FakeTracks.kt`, `F/ui/TestApp.kt`
- Create or change their tests in `PT/tracks`, `PT/record`, `AT/record`; create `PT/projects/NativeProjectsTest.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. AC10: each cell of the table of the design, with a save that fails and a name that is cancelled.
2. Record, Export, import and the end of the app during a save.
3. `NativeProjectsTest`, real library: export before closing and after opening, byte for byte; 8 tracks of 2 minutes saved and opened, with the times written in the log.

## To do

1. As in the ADR. Without a projects folder everything stays as today: the existing tests pass unchanged, but for the constructors.
2. `TracksController` is already 800 lines: what does not need its state goes in `ProjectWork` or a file of its own, asked to the PM first.
3. From 006-02: the store checks neither the rate nor the length of a sound; `open` gives a null duration for one that cannot be read, or that is a link. Such a file is never opened: its track is flat. A rate or a length that differs from the project file is treated the same.
4. A folder that holds only the user's files keeps its name taken, and a save there answers `NotSaved`: the dialog must refuse the name before, as one that is used.
5. From 006-03: `SafetyCopy.changed(null)` also deletes the copy that `readAtStart` returned. It must not be called before the user has answered (**Continue** or **Discard**, task 06). Its thread is used for nothing else.
6. From 006-04: `TracksController` passes `sounds = emptyList()` to `Step` for now. It must be `work.sounds`, or Undo empties the project and `tidy` deletes its sounds: a test must fail without it. `player.moved` pauses without telling the listener: pause first.
7. From 006-07: `canChange`, `changed(store.list())` after every save outcome and after `tidy`, as in its dev log. The text of `NotChanged` is in the design.

## Done when

- [ ] AC3, AC5, AC7, AC8, AC10 to AC13, AC24, AC28, for the controller
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

Save this sound, a damaged project's sounds, waiting work at the start (06). Drawing (08, 09).
