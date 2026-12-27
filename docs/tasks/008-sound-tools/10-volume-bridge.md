# Task 008-10: Volume with the real library

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-10`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0017](../../adr/0017-volume-of-sounds.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 08, 09
- **In parallel with:** 11, 12

## Goal

JNI: gains, `readLoudness`. In: `bridge`, `shared`.

## Files

Only these may change, plus the dev log `docs/devlog/008-10.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

`bridge/include/muffledduck/bridge/TrackSound.hpp`, `bridge/src/TrackSound.cpp`, `bridge/jni/TrackJni.cpp`, `S/tracks/{NativeTrackEngine,TrackEngine}.kt`, `C/bridge/TrackSoundTest.cpp`, new `PT/tracks/NativeVolumeTest.kt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

Tests with the real library: the recording's file stays identical byte for byte, and a log line without a name is written for each handled error. The default body of `TrackEngine.loudness` goes.

From the review of 008-08, for which `edit/src/LoudnessMeter.cpp`, `C/edit/{LoudnessMeter,GainLayer}Test.cpp` are part of this task too:

- `loudnessOf` is 20 times slower on exact silence, because the states of its filters become subnormal numbers, and a **Repeat** with gaps makes such silence. Set tiny states to 0 once per block, without a change of any result above the silence, and give the time before and after in the dev log.
- `readLoudness` puts `FiniteSound` under the edits, as `readTrack` does. Test it with a file that holds a sample that is not a number.
- Test two Volume edits over the same frames, and a Volume after a Cut and after a Repeat.

## Done when

- [ ] Criteria covered: AC14, AC15, AC19, AC21 (mix, export), AC22, on the real library
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
