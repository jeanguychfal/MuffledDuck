# Task 001-06: The take, the meter, the list and the notice

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-06`
- **ADR:** [0005](../../adr/0005-recording-in-the-app.md), sections "Classes and threads", "A take", "Files", "API" and "Tests"
- **Design:** [Behavior](../../design/001-record-audio.md#behavior)
- **Needs:** 001-05

## Goal

`RecordController`: the state machine of a take, the level meter values, the list of recordings and the two notices.

## Files

Only these may change, plus the dev log `docs/devlog/001-06.md`.

- `android/app/src/main/java/com/muffledduck/app/record/RecordController.kt`: create, with its state types
- `android/app/src/test/java/com/muffledduck/app/record/RecordControllerTest.kt`: create
- `android/app/src/test/java/com/muffledduck/app/fakes/FakeRecording.kt`: change
- `android/app/src/test/java/com/muffledduck/app/record/RecordingStoreTest.kt`: change
- `android/app/src/test/java/com/muffledduck/app/record/PlaybackControllerTest.kt`: change
- `android/app/src/test/java/com/muffledduck/app/audio/AudioControllerTest.kt`: change
- `android/app/src/main/java/com/muffledduck/app/record/PlaybackController.kt`: change, comment of `close()` only

## To do

1. Implement every line of the "A take" table, the call check, recovery at start, the meter, rename and delete.
2. It imports nothing from `android.*`.
3. A recovered take that cannot be read (null `durationMs`) gets no notice (AC45).
4. From the review of 001-03: `FakeRecorderEngine.startTake` returns false while the previous take has not been collected with
   `finishTake()`, like the real recorder. `recoveryNeverOverwritesAndReturnsNewestFirst` really checks the order.
5. From 001-04: `startTake` returns true even if the input has stopped; the take then ends by itself after 2 s without sound. This must
   give the `CouldNotStart` notice.
6. From 001-05: `PlaybackController.close()` gives up its hold on the microphone, so call it before `KeepOpen`. It returns false for a
   recording that failed: no wait is needed then.
7. From the review of 001-05 (remarks 1 to 4 and 6 in its dev log), missing tests: a player callback that arrives after `close()` (the fake
   must be able to send it late); slider moved while opening, then pause; no position update after the player pauses by itself;
   `InputHold.None` does not reopen a dead stream. The comment of `close()` says that a failed recording gives false.

## Done when

- [ ] AC2, AC3, AC10 to AC15, AC17, AC41, AC45 (controller part)
- [ ] AC20, AC21: meter fall, too-loud message kept during a take, 3 s otherwise
- [ ] AC25, AC34: playback closed before a take; rename and delete ignored unless idle
- [ ] Unit tests: every line of the take table and each notice, with fakes and a test clock
- [ ] Reviewer approved, dev log written

## Out of scope

Wiring and screens.
