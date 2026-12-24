# Task 005-02: Mix logic in Kotlin

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-02`
- **ADR:** [0011](../../adr/0011-mix.md), sections "Time", "What happens", API (Kotlin), Tests (`PT/mix/`)
- **Design:** [005](../../design/005-mix.md)
- **Needs:** none

## Goal

`MixController` holds the mix and does everything the screen will ask, with a fake engine. Nothing is drawn.

## Files

Only these may change, plus the dev log `docs/devlog/005-02.md`.

- Create `S/mix/{MixEngine,MixState,MixTime,MixController}.kt`, `F/fakes/FakeMixing.kt`, `PT/mix/{MixTime,MixController,MixAndTakes}Test.kt`
- Change `S/record/{RecordController,RecordingStore}.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt`, `AT/record/RecordingStoreTest.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

1. The interfaces and `MixState`, exactly as in the ADR: tasks 03 and 04 start from them.
2. `MixTime`, then `MixController`, row by row of the table "What happens". One test at least per row.
3. The changes in `RecordController`, `RecordingStore` and `RecordWiring`.

## Done when

- [ ] AC3 to AC5, AC7, AC9, AC14, AC16 to AC24, AC26, for the logic
- [ ] The tests that the ADR lists for this part pass
- [ ] Reviewer approved, dev log written

## Out of scope

The native engine, screens, texts.
