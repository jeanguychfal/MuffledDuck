# Task 010-10: A tempo that varies, in the engine

- **Feature branch:** `feature/010-tempo-marks-even-out`
- **Task branch:** `task/010-tempo-marks-10`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), section 5, the API of `tempo/`, "The splices", the tests of slice 7, task 7.1
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), none: no screen
- **Needs:** none
- **In parallel with:** 010-07 to 010-09

## Goal

`TempoSource` follows a broken line of tempo, and gives the same samples as today for one tempo.

## Files

Only these may change, plus the dev log `docs/devlog/010-10.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `tempo/`, `bridge/include/`, `bridge/src/{MixWriter,SplicePlanner}.cpp`, `bridge/jni/TrackJni.cpp`: change
- `S/tracks/{TrackEngine,NativeTrackEngine,SplicePlans}.kt`, `FX/fakes/FakeTracks.kt`: change
- `tests/tempo/`, `tests/bridge/`, `PT/tracks/NativeTempoTest.kt`: tests
- `docs/adr/0022-prototype/`: delete, once its work is in the library

## To do

1. Tests first.
2. `Node`, the constructor of `TempoSource` with nodes, and `nodes` in `Sound` of the bridge, as in the API of the ADR. The prototype in `docs/adr/0022-prototype/varying-tempo.patch` is a throwaway: take its method, not its code as it is.
3. Same samples as before with two nodes, and with the constructor of today.
4. The nodes through JNI to `TrackEngine`; the plans in `SplicePlans` are kept by nodes too. An empty list is the tempo alone: every caller of today goes on without a change.

## Done when

- [ ] The library tests of slice 7 in the ADR's table: error at every splice and node, two nodes against one tempo, any order of reading, clicks, a steady note
- [ ] The tests of each library stay under 3 s in debug
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

`SpeedMap`, **Even out**, the file and the screens (the next tasks of slice 7).
