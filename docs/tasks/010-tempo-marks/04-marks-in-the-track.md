# Task 010-04: Marks in the track, and Match with them

- **Feature branch:** `feature/010-tempo-marks-marks`
- **Task branch:** `task/010-tempo-marks-04`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), sections 2 and 3, API of `Track`, `PlaybackController`, `TrackPlayer`, `TracksController`, "Match with marks", task 2.2
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Marks", "How the app fills in the lines", "What Match does"
- **Needs:** 010-02, 010-03
- **In parallel with:** nothing

## Goal

The window can add and remove marks, knows the lines and the BPM they give, and **Match** uses them. Nothing new is drawn: that is 010-05.

## Files

Only these may change, plus the dev log `docs/devlog/010-04.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{Track,TracksController,TracksState,MatchTool,TrackPlayer,BeatEngine,BeatSearch}.kt`, `S/record/PlaybackController.kt`: change
- `S/tracks/{MarkTool,TrackTempo}.kt`: create
- `PT/tracks/`, `android/app/src/test/java/com/muffledduck/app/record/PlaybackControllerTest.kt`, `FX/fakes/`: tests; `PT/tracks/MarkToolTest.kt`: create; `tests/beat/MarksTest.cpp`: point 9 only

## To do

1. Tests first.
2. Marks in `Track`, frames of the recording. Add and remove are one step of Undo each, change no sample, and prepare nothing again while playing.
3. `markBeat(touchedMsAgo)`: at the cursor, or while playing at what is heard at the touch, asked of the player. A new mark less than 0.15 s from another replaces it. In a repeated part: one mark, shown in each copy.
4. `linesOf` gives the lines of the marks when there are some. The state also gives the BPM as heard, the place of the next mark, the place not sure, and the slowest and fastest tempo, for 010-05.
5. **Match** takes the grid of the marks, for the track and for the reference. One mark without a found beat: nothing is changed. One mark on a found beat: the found grid, moved.
6. *Save this sound* removes the marks of its track until slice 3.
7. Remove the default body of `BeatEngine.marked`; `NoBeatEngine` answers as its other functions do.
8. (Review of 010-03) `grid.beats` can be shorter than the marks given, when a cut brings two within 0.15 s: never pair the two by index. The fake does not leave them out: make it, if a test needs it.
9. (Review of 010-03) In `tests/beat/MarksTest.cpp`, cover the lines before the first beat of a drifting grid (a grid that starts at 2 s) and its halfway lines at a slow tempo.
10. (Review of 010-02) `findingBeats` does not exclude `busy` and `opening`, which also stop the search: exclude them.

## Done when

- [ ] AC11, AC12 (without the drag), AC14 to AC16, for the data
- [ ] A mark added while playing: the program does not change
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Drawing and texts (010-05), the project file (010-06), dragging a mark (slice 6).
