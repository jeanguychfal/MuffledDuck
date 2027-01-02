# Task 010-25: Where to split

- **Feature branch:** `feature/010-tempo-marks-split-advice`
- **Task branch:** `task/010-tempo-marks-25`
- **ADR:** [0023](../../adr/0023-sections.md), "Where to split", task 10.1
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "What helps", "New texts" (10), AC30
- **Needs:** 010-23, 010-24
- **In parallel with:** nothing

## Goal

When the marks do not fit one tempo because the music changes tempo once, **Match** names the place: "Up to 0.16 s apart. Split near 0:23."

## Files

Only these may change, plus the dev log `docs/devlog/010-25.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `beat/include/muffledduck/beat/Split.hpp`, `beat/src/Split.cpp`, `tests/beat/SplitTest.cpp`: new; the CMake lists of `beat` and its tests
- `BeatJni.cpp`, `S/tracks/{BeatEngine,NativeBeatEngine}.kt`, `S/ui/tracks/MatchRow.kt`, `S/ui/TempoPhrases.kt`: change
- `PT/tracks/`, `PT/ui/`, `FX/` (the fake engine): tests; `AT/` for a screen that changes

## To do

1. Tests first.
2. `whereToSplit`: each mark with three on each side, itself included; named if the largest distance comes down to **a third** or less.
3. The sentence replaces "Try ⋮ Even out" where that one is shown, and "No clear beat in *name*" (or the line of the BPM, if no other track is named) where **Match** refuses the current track, not the reference, with marks over 0.05 s apart; both only if **Split here** works at that place. Otherwise nothing changes.
4. With sections: the marks of the section at the cursor alone. The time is where the mark is heard now, as the ruler writes it; a mark heard twice: its first place in the section.
5. It never splits by itself.

## Done when

- [ ] AC30 through the app, with the real engine; the rows of the ADR for a steady player
- [ ] Going to the place that is named, **Split here**, then **Match**: both sections match
- [ ] 1,000 marks: not worked out again at each drawing
- [ ] At most 2 new screen tests
- [ ] The affected tests pass, without warnings; no test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

A button that goes to the place or splits there.
