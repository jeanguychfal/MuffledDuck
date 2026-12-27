# Task 008-02: Repeat as data, and time through copies

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-02`
- **ADR:** [0016](../../adr/0016-sound-tools.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** none
- **In parallel with:** 01, 14

## Goal

Data: the kind, the four functions of time, shapes, pieces, bisection. In: `shared`: `tracks`, time in `ui/tracks`.

## Files

Only these may change, plus the dev log `docs/devlog/008-02.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/tracks/Shapes.kt`, `PT/tracks/ShapesTest.kt`; `S/edit/FrameRange.kt`, `S/tracks/{Track,Placing,Program,EditedTime,NoteBars,TrackPlayer}.kt`, `S/tracks/TracksController.kt` (`when`, `timeOf`), `S/ui/tracks/{TrackWaveform,TrackLanes,TrackNotes,TracksScreen}.kt` (only time) and their tests

Added by the PM on 2026-12-25, as the new kind does not compile without them: `S/projects/ProjectText.kt` (its name and its length, not the format of task 03) and `F/fakes/FakeTracks.kt` (its length).

## To do

Write the tests first: those that the ADR lists for this part, and the criteria below. The ADR has the API, the rules and the thresholds.

Time in the window goes through the copies everywhere. Nothing offers Repeat yet, and nothing looks different.

## Done when

- [ ] Criteria covered: AC4, AC10
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
