# Task 010-03: The library that turns marks into lines

- **Feature branch:** `feature/010-tempo-marks-marks`
- **Task branch:** `task/010-tempo-marks-03`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), section 3, API and rules of `beatsOfMarks`, task 2.1
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "How the app fills in the lines"
- **Needs:** none
- **In parallel with:** 010-01, 010-02

## Goal

`beatsOfMarks` and `linesAcross` in `beat/`, and `BeatEngine.marked` that calls them.

## Files

Only these may change, plus the dev log `docs/devlog/010-03.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `beat/include/muffledduck/beat/Marks.hpp`, `beat/src/Marks.cpp`: create; `beat/CMakeLists.txt`: change
- `bridge/jni/BeatJni.cpp`, `S/tracks/{BeatEngine,NativeBeatEngine}.kt`, `FX/fakes/FakeBeats.kt`: change
- `tests/beat/MarksTest.cpp`: create; `tests/CMakeLists.txt` (if tests are listed there), `PT/tracks/NativeBeatsTest.kt`: change

## To do

1. Tests first, those of the ADR for slice 2 that concern the library.
2. `beatsOfMarks` and `linesAcross` exactly as in the ADR, then `marked` through JNI. `match` does not change.
3. 100 players who waver by 2%, taps 0.03 s off, a mark at each place named, fixed seeds: no count that is sure is wrong.
4. `match` with the grid of two marks: tempos up to 15% apart, half and double, a reference with marks: 0.02 s.

## Done when

- [ ] AC14, AC16, for the numbers
- [ ] The C++ tests of `beat` added here take under 3 s in debug
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The window (010-04, 010-05), `whereToSplit`.
