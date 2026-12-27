# Task 008-17: The Tempo tool

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-17`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 14, 15
- **In parallel with:** 16

## Goal

Tempo tool, percentage of the preparation. In: `shared`: `tracks`.

## Files

Only these may change, plus the dev log `docs/devlog/008-17.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/tracks/TempoTool.kt`, `PT/tracks/TempoToolTest.kt`; `S/tracks/{TracksController,TracksState,TrackPlayer}.kt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

Bound every typed or dragged value before converting it, and test a huge one: that was the fault found in task 05.

## Done when

- [ ] Criteria covered: AC29, AC30, AC33, AC34 (steps, percentage)
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
