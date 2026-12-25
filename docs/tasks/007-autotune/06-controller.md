# Task 007-06: Controller

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-06`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), "What happens", API
- **Design:** [007](../../design/007-autotune.md), "Opening, leaving, removing", "Hearing and comparing", "States"
- **Needs:** 007-04
- **In parallel with:** 03, 05, 07

## Goal

The window's controller opens the autotune, searches the notes in the background, and makes one step of Undo for each change. Tested with a fake engine. Nothing is drawn.

## Files

Only these may change, plus the dev log `docs/devlog/007-06.md`.

- Create `S/tracks/NoteSearch.kt`, `F/fakes/FakePitch.kt`, `PT/tracks/{NoteSearch,AutotuneController}Test.kt`
- Change `S/tracks/{TracksController,TracksState}.kt`, `S/record/RecordController.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt`, `PT/tracks/{TracksController,TracksState,TracksAndTakes}Test.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- A late outcome must arrive after the next opening, or its test passes without the check ([003-03](../../devlog/003-03.md))
- Tests: `openAutotune` just after an export and after "Too loud", for a map with notes, `None`, no map, and an autotune already there: both messages are gone. A lone track replaced with the panel open: closed; one that cannot be read, or is already open: the panel stays

From the review of 007-04:

- Do not call `TrackHistory.pushSwitch` when `setAutotune` changes nothing: it would add a step.
- Log a line when `PitchEngine.open` gives null: `NoPitchEngine` logs nothing.
- Switch off, change the level, **Undo**, switch on: `pushSwitch` joins the two switches. The ADR words it so; keep it.

## Done when

- [ ] Criteria: AC1, AC2, AC9, AC13 to AC18, but what is drawn.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The screens, the real engine, part 2 (`moveNotes`, `originalNotes`, `automaticNotes`).
