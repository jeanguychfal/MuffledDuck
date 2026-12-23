# Task 003-03: Editor logic in Kotlin, nothing drawn

- **Feature branch:** `feature/003-waveform-editing`
- **Task branch:** `task/003-waveform-editing-03`
- **ADR:** [0009](../../adr/0009-editor-in-the-app.md), sections Playback, Saving, State, API and Tests
- **Design:** Behavior, Selection, Listening, Undo, Save, Leaving of the [design](../../design/003-waveform-editing.md)
- **Needs:** none

## Goal

Everything the editor decides, tested with a fake native side: state, cursor, selection, playback, undo, save, leaving.

## Files

Only these may change, plus the dev log `docs/devlog/003-03.md`.

- Create `S/edit/{EditEngine,EditController,EditState,Viewport,Selections,WaveformGeometry,EditTime}.kt`, `F/fakes/FakeEditing.kt`,
  `PT/edit/{EditController,Viewport,Selections,WaveformGeometry,EditTime,EditedName}Test.kt`
- Change `S/record/{RecordController,PlaybackController,RecordingStore,RecordingNames}.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt`, `AT/record/{RecordController,PlaybackController,RecordingStore,RecordingNames}Test.kt`, `PT/pc/ClosingTest.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. The interfaces and pure functions of the ADR's API first, then `EditController`.
2. `RecordingStore.newEdit`, recovery of `.wav.saving`, `RecordingNames.edited`.
3. `POSITION_PERIOD_MS` from 100 to 33 (AC23), with its comment and `thePositionFollowsThePlayerTenTimesASecond`, adapted and renamed.
4. `RecordController` owns the editor. The defaults of the new parameters keep the existing tests unchanged.

## Done when

- [ ] Every line of the first row of ADR 0009's test table has a test in `apps/pc/src/test/kotlin/com/muffledduck/app/edit/`
- [ ] AC4 to AC6, AC9 to AC14, AC20, AC21, AC23, AC25 to AC28, AC30 to AC33, for their part without drawing
- [ ] `ClosingTest`: closed during a save, the recording is complete
- [ ] The existing Android and PC tests pass; those that cannot run here compile
- [ ] Reviewer approved, dev log written

## Out of scope

The real library, any screen.
