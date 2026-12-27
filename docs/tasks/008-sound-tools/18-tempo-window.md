# Task 008-18: The window: Tempo

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-18`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 17
- **In parallel with:** 16, 21

## Goal

Window: Tempo. In: **Tracks window**, panel, large view, lanes.

## Files

Only these may change, plus the dev log `docs/devlog/008-18.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/ui/tracks/{TempoPanel,TempoDrag}.kt`, `PT/ui/TempoPanelTest.kt`; the files of 06: New `S/ui/tracks/{ToolsMenu,RepeatPanel}.kt`, `PT/ui/RepeatPanelTest.kt`; `S/ui/tracks/{TrackPanel,TracksScreen,TrackWaveform,WaveShape,TrackDialogs}.kt`, `S/ui/Phrases.kt`, `PT/ui/*`, `AT/ui/{Tracks,Autotune,Screenshot}Test.kt`, `screenshots.sha256`, `S/ui/tracks/TrackLanes.kt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

New screenshots in both sizes, looked at before their hashes are accepted. The tempo can be set without dragging, with its spoken labels.

From task 15: `TrackWaveform.isStill` ignores the tempo. From the review of 12: the preview of a drag must give exactly what the release gives, and a test must see the waveform itself follow the finger; no test may wait on something that it holds itself.

## Done when

- [ ] Criteria covered: AC29, AC30, AC34 (text), AC35, **AC37**
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
