# Task 010-22: Match a track with sections: the engine

- **Feature branch:** `feature/010-tempo-marks-match-sections`
- **Task branch:** `task/010-tempo-marks-22`
- **ADR:** [0023](../../adr/0023-sections.md), "Match", "API", "Tests", task 9b.1
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Sections", AC28
- **Needs:** 010-18
- **In parallel with:** 010-20, 010-21

## Goal

Given the beats of a reference and of each section, the engine gives the tempo of each section and the place of the track, so that all stay in step.

## Files

Only these may change, plus the dev log `docs/devlog/010-22.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `beat/include/muffledduck/beat/Sections.hpp`, `beat/src/Sections.cpp`: create; `beat/CMakeLists.txt`, `bridge/jni/BeatJni.cpp`, `S/tracks/{BeatEngine,NativeBeatEngine}.kt`, `FX/fakes/FakeBeats.kt`: change
- `tests/beat/SectionsTest.cpp`: create; `tests/` build file, `PT/tracks/NativeBeatsTest.kt`: tests

## To do

1. Tests first.
2. `matchSections` as in "Match": anchor, forward, the fit of all places at once, tempos rounded one after the other. The last section without beats keeps its tempo exactly. Nothing changes if a mark stays over 0.3 s away.
3. `asOne`: the beats of a reference with sections as one grid.
4. Through the JNI: `matchSections` and `PlacedSection`, `SectionsMatch`. Nothing in the app asks yet.
5. **To check first** (ADR): with a reference at any tempo, near 70 and 150%, a few tracks in 1,000 had a mark 0.3 s off in the prototype. Measure it with the last rule, and write the figure in the dev log.

## Done when

- [ ] AC28 at the level of the engine, with the limits of the table "Tests"
- [ ] A second match changes nothing, `==`
- [ ] Under 1 s more for the tests of `beat/`
- [ ] The affected tests pass, without warnings; no test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Who asks (010-23).
