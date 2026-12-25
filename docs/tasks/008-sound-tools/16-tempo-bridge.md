# Task 008-16: Tempo with the real library

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-16`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 14, 15
- **In parallel with:** 17, 18

## Goal

`MixWriter`, `SplicePlanner`, JNI, `SplicePlans`. In: `bridge`, `shared`.

## Files

Only these may change, plus the dev log `docs/devlog/008-16.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `bridge/include/muffledduck/bridge/SplicePlanner.hpp`, `bridge/src/SplicePlanner.cpp`, `C/bridge/SplicePlannerTest.cpp`, `S/tracks/SplicePlans.kt`, `PT/tracks/NativeTempoTest.kt`; `bridge/{include/muffledduck/bridge,src}/MixWriter.*`, `bridge/jni/TrackJni.cpp`, `bridge/CMakeLists.txt`, `C/CMakeLists.txt`, `S/tracks/NativeTrackEngine.kt`, `C/bridge/MixWriterTest.cpp`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

`TempoSource` checks the plans that come from Kotlin: a wrong one is refused and logged without a name, never played. The recording's file stays identical byte for byte.

## Done when

- [ ] Criteria covered: AC27 (100%), AC31, AC33, AC34 (export, save)
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
