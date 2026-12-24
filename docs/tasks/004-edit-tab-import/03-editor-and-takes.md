# Task 004-03: Editor and takes

- **Feature branch:** `feature/003-waveform-editing` (shared with 003, as the PO asked)
- **Task branch:** `task/004-edit-tab-import-03`
- **ADR:** [0010](../../adr/0010-edit-tab-import.md), sections "A take while the editor is open", "Edit in the menu of the Record tab", API, Tests
- **Design:** [004](../../design/004-edit-tab-import.md)
- **Needs:** nothing

## Goal

A take and the playback of the list live beside an open editor, and a recording can be asked for while another is open. Nothing is drawn.

## Files

Only these may change, plus the dev log `docs/devlog/004-03.md`.

- Create `PT/edit/EditorAndTakesTest.kt`
- Change `S/edit/{EditController,EditState}.kt`, `S/record/RecordController.kt`, `PT/edit/EditControllerTest.kt`, `AT/record/RecordControllerTest.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. The tables of the two sections of the ADR, row by row, each with its test.
2. `isOpen` stays until 004-06 removes it.

## Done when

- [ ] AC6, AC8 to AC11, AC13, AC30 to AC32, for the logic
- [ ] The app still works as before for the user: the editor is still in the Record tab
- [ ] Reviewer approved, dev log written

## Out of scope

Screens, import.
