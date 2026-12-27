# Task 008-27: The window: beat lines

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-27`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md), [0019](../../adr/0019-automatic-tempo.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 26
- **In parallel with:** nothing

## Goal

Window: lines, holding and sticking, in the list too. In: **Tracks window**, large view, lanes.

## Files

Only these may change, plus the dev log `docs/devlog/008-27.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/ui/tracks/BeatLines.kt`, `PT/ui/BeatLinesTest.kt`; `S/ui/tracks/{TempoDrag,TrackWaveform,TrackLanes}.kt`, `S/tracks/Placing.kt`, `PT/tracks/PlacingTest.kt`, `AT/ui/ScreenshotTest.kt`, `screenshots.sha256`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

New screenshots, looked at before their hashes are accepted. The user can correct by hand what **Match** set wrong, on the same graph.

## Done when

- [ ] Criteria covered: AC49, AC51 (lines)
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
