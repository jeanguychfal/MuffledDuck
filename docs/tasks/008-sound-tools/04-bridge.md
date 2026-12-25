# Task 008-04: Repeat with the real library

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-04`
- **ADR:** [0016](../../adr/0016-sound-tools.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 008-01, 008-02
- **In parallel with:** 03, 05, 06

## Goal

JNI, with the real library. In: `bridge`, `shared`.

## Files

Only these may change, plus the dev log `docs/devlog/008-04.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

`bridge/jni/TrackJni.cpp`, `S/tracks/NativeTrackEngine.kt`, `C/bridge/{TrackSound,MixWriter}Test.cpp`, `PT/tracks/NativeTracksTest.kt`

## To do

Write the tests first: those that the ADR lists for this part, and the criteria below. The ADR has the API, the rules and the thresholds.

Also the test that 03 left: a project with a Repeat, saved, opened and exported, gives the same file byte for byte (AC11). For it, `PT/projects/NativeProjectsTest.kt` is part of this task.

From the review of 008-02: compare `Shapes` with the peaks of the real library in `NativeTracksTest`. "Never lower" cannot hold within 5 ms of a joint, because `Shapes.repeated` does not know the blends: leave that part out, and say so in the test.

## Done when

- [ ] Criteria covered: AC5, AC6, AC11 (export), on the real library
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
