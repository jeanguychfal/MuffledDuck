# Task 010-18: Count the beats of a section by its neighbor

- **Feature branch:** `feature/010-tempo-marks-sections`
- **Task branch:** `task/010-tempo-marks-18`
- **ADR:** [0023](../../adr/0023-sections.md), "API" (`beatsOfMarks`, `neighbor`), "Tests", task 9a.2
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Sections"
- **Needs:** 010-15
- **In parallel with:** 010-17

## Goal

With marks a few beats apart in a section, the app counts the beats between them by the tempo of the section beside.

## Files

Only these may change, plus the dev log `docs/devlog/010-18.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `beat/include/muffledduck/beat/Marks.hpp`, `beat/src/Marks.cpp`, `bridge/jni/BeatJni.cpp`, `S/tracks/{BeatEngine,NativeBeatEngine,BeatSearch}.kt`, `FX/fakes/FakeBeats.kt`: change
- `tests/beat/MarksTest.cpp`, `PT/tracks/{NativeBeatsTest,BeatSearch*}.kt`: tests

## To do

1. Tests first.
2. `beatsOfMarks(..., bool neighbor = false)`: the nearest two marks are then the number of beats that brings the period nearest to `likely`, in octaves, instead of one. Sure only up to 4 beats.
3. Through the JNI: `marked` gets `neighbor: Boolean`. Nothing in the app asks for it yet: every call passes `false`, and gives today's results, `==`.

## Done when

- [ ] 3, 5, 4 and 6 beats apart, 6% away: right; 16 apart: never sure
- [ ] Under 0.3 s more for the tests of `beat/`
- [ ] The affected tests pass, without warnings; no test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Who asks with `neighbor` (010-20).
