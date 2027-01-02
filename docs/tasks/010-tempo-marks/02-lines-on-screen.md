# Task 010-02: Lines, "no clear beat" and progress on the screen

- **Feature branch:** `feature/010-tempo-marks-lines`
- **Task branch:** `task/010-tempo-marks-02`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), task 1.2
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Lines as soon as Tempo opens"
- **Needs:** 010-01
- **In parallel with:** 010-03

## Goal

The lines show in every lane and in the large view as soon as they are found.

## Files

Only these may change, plus the dev log `docs/devlog/010-02.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/ui/tracks/{BeatLines,TrackLanes,TracksScreen}.kt`, `S/ui/Phrases.kt`: change
- `S/tracks/{MatchTool,BeatSearch}.kt`, `PT/tracks/{MatchToolTest,BeatSearchTest}.kt`: only for points 6 to 9
- `PT/ui/{BeatLinesTest,TrackLanesTest,TracksScreenTest}.kt`, `AT/java/com/muffledduck/app/ui/ScreenshotTest.kt`, `AT/screenshots.sha256`: tests

## To do

1. Tests first.
2. "no clear beat" in the lane of a track that was searched and has none, not while it is still being searched.
3. The progress in the second line, as in the design. Nothing waits for it.
4. 8 dp between lines in the large view, 16 dp in a lane. All go when the tool closes.
5. Look at each new screenshot before accepting its hash.
6. (Review of 010-01) A track without a clear beat, cut after a **Match**, shows "no clear beat" while its new beats are worked out: `linesOf` must be null then.
7. (Review of 010-01) A failed `engine.beats` is kept as "no beat" after `retry()`, and hides the lines of a later **Match**. Try it again.
8. (Review of 010-01) `findingBeats` keeps its last value while an export or a save has stopped the search: no frozen percentage on the screen.
9. (Review of 010-01) In `MatchToolTest`, two assertions on `shownLines` also pass on null: assert the lines expected. Test that a file that cannot be read leaves no search shown.
10. (Review of 010-01) Check that lines of two tempos in the large view (`TrackBeats.beside`) keep to AC5: each track's own lines are 8 dp apart or more.

## Done when

- [ ] AC1 to AC5
- [ ] At most 8 new screen tests in the slice
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Marks, the band, changes of the panel (slice 2).
