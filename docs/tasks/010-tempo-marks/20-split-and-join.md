# Task 010-20: Split, join, and a BPM for each section

- **Feature branch:** `feature/010-tempo-marks-sections`
- **Task branch:** `task/010-tempo-marks-20`
- **ADR:** [0023](../../adr/0023-sections.md), "Data, edits and Undo", "A tempo set by hand", "Until 9b", task 9a.4
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Sections", "The BPM"
- **Needs:** 010-17, 010-18
- **In parallel with:** 010-19

## Goal

Without a screen: the user splits a track, joins it, and sets the BPM of each section by hand.

## Files

Only these may change, plus the dev log `docs/devlog/010-20.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{MarkTool,TempoTool,MatchTool,EvenTool,TrackTempo,TrackHistory,TracksState,TracksController}.kt`: change; `S/tracks/SectionTool.kt`: create
- `FX/fakes/`, `PT/tracks/`: tests

## To do

1. Tests first.
2. `splitHere`, `joinHere`: one step each, with a mark first if there is none. Disabled while playing, and under 2 seconds from an end of the track or of a section.
3. Marks and starts move together: dragging the mark of a start (010-09) moves the start, never past another one; **Remove mark** joins; a new mark that replaces it takes the start over.
4. `MatchState` is keyed by `PartId`: lines, marks, BPM and second line are those of each section, asked with `neighbor`.
5. The BPM and **Original tempo** do the section at the cursor. `sectionsByHand`, in each `Step`.
6. Until 9b, a track with sections counts as set by hand: **Match** from another track names it and leaves it; **Match** and **Even out** are disabled on it, and it cannot be the reference.
6. (Review of 010-18) `tests/beat/MarksTest.cpp` may change for one test: with `neighbor`, the nearest two marks are not the first two (marks at 1.0, 4.0, 6.0 and 7.5 s, `likely` 0.53: counts 0, 6, 10, 13).
7. (From 010-17) Add `sections` wherever `tempo` and `evening` are compared or remembered.
8. (Review of 010-17) `speedMap.tempos`, `beyond`, `evened` and `unevened` are of the whole track, not of a section. `part(n)` is only where a section is heard first. `joined` can give the track back unchanged, at 31 minutes: **Remove mark** on a start then still removes the mark, or says why not.
9. (Second review of 010-17) Lines and marks of a section are placed with `ticksAt(first + x)` of the whole track, not with `part(n).ticks(x)`: this one is up to 35 ms off on an evened track, and AC2 allows 30. Test it on an evened track.

## Done when

- [ ] AC26, AC27, AC29 and AC31, without the screens
- [ ] A track without a split behaves as before: no existing test changes, but for the key of `MatchState`
- [ ] The affected tests pass, without warnings; no test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

**Match** and **Even out** by section (9b).
