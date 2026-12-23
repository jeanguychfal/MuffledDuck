# Task 001-05: Microphone hold and playback rules

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-05`
- **ADR:** [0005](../../adr/0005-recording-in-the-app.md), sections "`AudioController` changes", "Playback", "API" and "Tests"
- **Design:** [Playback](../../design/001-record-audio.md#playback)
- **Needs:** 001-03

## Goal

The microphone stays open during a take and closed during playback, and one recording plays at a time.

## Files

Only these may change, plus the dev log `docs/devlog/001-05.md`.

- `android/app/src/main/java/com/muffledduck/app/audio/AudioController.kt`: change
- `android/app/src/test/java/com/muffledduck/app/audio/AudioControllerTest.kt`: change
- `android/app/src/test/java/com/muffledduck/app/fakes/FakeEngines.kt`: change
- `android/app/src/main/java/com/muffledduck/app/record/PlaybackController.kt`: create, with `PlaybackState`
- `android/app/src/test/java/com/muffledduck/app/record/PlaybackControllerTest.kt`: create

## To do

1. Add `AudioNeed.InputLevel`, `InputHold` and `setInputHold`, including the reopening of a dead stream with `KeepOpen`.
2. Implement `PlaybackController`. It imports nothing from `android.*`.
3. From 001-04: `FilePlayer.close()` does not cancel an `open()` in progress on the `audio-control` thread. If playback was closed, or another
   recording chosen, meanwhile, close the player again when `open()` returns.

## Done when

- [ ] AC7, AC8 (controller part): one `startCount` through Record, all tabs and back; `setInput` ignored during a take
- [ ] AC23, AC24, AC26, AC42 (controller part)
- [ ] Unit tests: the `AudioController` and playback rows of the ADR test table
- [ ] Reviewer approved, dev log written

## Out of scope

The take itself, screens.
