# Task 008-25: The Match tool

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-25`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md), [0019](../../adr/0019-automatic-tempo.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 24
- **In parallel with:** nothing

## Goal

`BeatSearch`, `MatchTool`, `byHand`. In: `shared`: `tracks`.

## Files

Only these may change, plus the dev log `docs/devlog/008-25.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/tracks/{BeatSearch,MatchTool}.kt`, `PT/tracks/{BeatSearch,MatchTool}Test.kt`; `S/tracks/{TracksController,TracksState,TrackHistory,TempoTool,ProjectSession,SpliceSearch}.kt`, the places of both apps that make a `TracksController`, `PT/tracks/{TracksController,TrackHistory}Test.kt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

A second **Match** adds no step, also for a track that drifts. AC46 is tested as a list of every public command of the controller.

From the review of 15: `undo` of the controller looks only at the length of the current track, so **Undo** of a **Match** that changed other tracks would not keep a whole view whole.

## Done when

- [ ] Criteria covered: AC38, AC40, AC41, AC42, AC45, AC46, AC47, AC48 (rule), AC49 (which lines), AC50
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
