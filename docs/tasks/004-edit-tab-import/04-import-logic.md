# Task 004-04: Import logic

- **Feature branch:** `feature/003-waveform-editing` (shared with 003, as the PO asked)
- **Task branch:** `task/004-edit-tab-import-04`
- **ADR:** [0010](../../adr/0010-edit-tab-import.md), sections "One import", "A part is missing", "A take while the editor is open", API, Tests
- **Design:** [004](../../design/004-edit-tab-import.md)
- **Needs:** 004-03

## Goal

`ImportController` runs an import from the chosen file to the list, with a fake engine. Nothing is drawn.

## Files

Only these may change, plus the dev log `docs/devlog/004-04.md`.

- Create `S/edit/{ImportEngine,ImportController,PickedSound}.kt`, `F/fakes/FakeImport.kt` (engine, chosen file, a dispatcher advanced by hand),
  `PT/edit/{ImportController,ImportedName}Test.kt`
- Change `S/record/{RecordController,RecordingStore,RecordingNames}.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt`, `AT/record/RecordingStoreTest.kt`,
  `P/pc/PcLoop.kt`, `PT/pc/PcLoopTest.kt`, `PT/edit/EditorAndTakesTest.kt` (point 3)

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. The import by the table "One import"; cancel, late ends, stop for a take.
2. Names, partial files, messages, the computer kept awake during an import.
3. From the review of 004-03: test that a take that fails to start (a call, no free space, refused by the engine), or that ends because the app is left, gives the
   open editor back with its edits.

## Done when

- [ ] AC10 to AC12, AC16 to AC21, AC25, AC28, AC29, AC32, for the logic
- [ ] Reviewer approved, dev log written

## Out of scope

The native engine, the pickers, the screen.
