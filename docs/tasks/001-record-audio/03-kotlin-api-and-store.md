# Task 001-03: Recording interfaces, names and file store

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-03`
- **ADR:** [0005](../../adr/0005-recording-in-the-app.md), sections "Files", "API" and "Tests"
- **Design:** [Names](../../design/001-record-audio.md#names)
- **Needs:** none

## Goal

The Kotlin interfaces the rest of the feature is built on, the naming rules, and the folder of recordings with its recovery at startup.

## Files

Only these may change, plus the dev log `docs/devlog/001-03.md`.

- `android/app/src/main/java/com/muffledduck/app/record/RecorderEngine.kt`: create, with `TakeResult`
- `android/app/src/main/java/com/muffledduck/app/record/CallMonitor.kt`: create
- `android/app/src/main/java/com/muffledduck/app/record/FilePlayer.kt`: create
- `android/app/src/main/java/com/muffledduck/app/record/Recording.kt`: create, with `RecordingSharer`
- `android/app/src/main/java/com/muffledduck/app/record/RecordingNames.kt`: create, with `NameProblem`
- `android/app/src/main/java/com/muffledduck/app/record/RecordingStore.kt`: create
- `android/app/src/test/java/com/muffledduck/app/fakes/FakeRecording.kt`: create
- `android/app/src/test/java/com/muffledduck/app/record/RecordingNamesTest.kt`: create
- `android/app/src/test/java/com/muffledduck/app/record/RecordingStoreTest.kt`: create

## To do

1. Write the interfaces and data types exactly as in the ADR. No file of this task imports `android.*`.
2. Implement `RecordingNames` and `RecordingStore`.
3. Write fakes of `RecorderEngine`, `CallMonitor`, `FilePlayer` and `RecordingSharer` that tasks 05 to 09 can control.

## Done when

- [ ] AC29: default names, and takes that never overwrite each other
- [ ] AC30 (rules): empty, forbidden and duplicate names
- [ ] AC14, AC36 (store part): recovery of a `.part` file with sound, without sound, and unreadable
- [ ] Unit tests: names; store in a temporary folder (recovery, collisions, rename, delete, order)
- [ ] Reviewer approved, dev log written

## Out of scope

Native code, controllers, screens.
