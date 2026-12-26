# Task 008-24: The beats with the real library

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-24`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md), [0019](../../adr/0019-automatic-tempo.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 23. It shares no file with parts 2 and 3 but two `CMakeLists.txt` with 16, so it does not wait for 19
- **In parallel with:** nothing

## Goal

`RisesFinder`, JNI, `BeatEngine` and its false one. In: `bridge`, `shared`.

## Files

Only these may change, plus the dev log `docs/devlog/008-24.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `bridge/include/muffledduck/bridge/RisesFinder.hpp`, `bridge/src/RisesFinder.cpp`, `bridge/jni/BeatJni.cpp`, `C/bridge/RisesFinderTest.cpp`, `S/tracks/{BeatEngine,NativeBeatEngine}.kt`, `F/fakes/FakeBeats.kt`, `PT/tracks/NativeBeatsTest.kt`; `bridge/CMakeLists.txt`, `C/CMakeLists.txt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

The recording's file stays identical byte for byte, and a log line without a name is written for each handled error.

## Done when

- [ ] Criteria covered: AC39, AC43 on files
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
