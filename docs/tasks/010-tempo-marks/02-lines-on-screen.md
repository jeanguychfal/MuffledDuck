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
- `PT/ui/{BeatLinesTest,TrackLanesTest,TracksScreenTest}.kt`, `AT/java/com/muffledduck/app/ui/ScreenshotTest.kt`, `AT/screenshots.sha256`: tests

## To do

1. Tests first.
2. "no clear beat" in the lane of a track that was searched and has none, not while it is still being searched.
3. The progress in the second line, as in the design. Nothing waits for it.
4. 8 dp between lines in the large view, 16 dp in a lane. All go when the tool closes.
5. Look at each new screenshot before accepting its hash.

## Done when

- [ ] AC1 to AC5
- [ ] At most 8 new screen tests in the slice
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Marks, the band, changes of the panel (slice 2).
