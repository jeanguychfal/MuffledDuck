# Task 008-05: The Repeat tool

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-05`
- **ADR:** [0016](../../adr/0016-sound-tools.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 008-02
- **In parallel with:** 03, 04

## Goal

Repeat tool, `Tool`, `Step.use`. In: `shared`: `tracks`.

## Files

Only these may change, plus the dev log `docs/devlog/008-05.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/tracks/{ToolWindow,RepeatTool}.kt`, `PT/tracks/RepeatToolTest.kt`; `S/tracks/{TracksController,TracksState,TrackHistory,ProjectWork}.kt`, `F/fakes/FakeTracks.kt`, `PT/tracks/{TrackHistory,TracksController,AutotuneController}Test.kt`

## To do

Write the tests first: those that the ADR lists for this part, and the criteria below. The ADR has the API, the rules and the thresholds.

`ToolWindow.change` takes a **list** of tracks from the start, for part 4 ([0019](../../adr/0019-automatic-tempo.md#what-parts-1-to-3-prepare)). Repeat gives one.

## Done when

- [ ] Criteria covered: AC2 (state), AC3, AC4, AC7, AC8, AC9
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
