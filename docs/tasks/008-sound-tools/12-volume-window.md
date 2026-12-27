# Task 008-12: The window: Volume

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-12`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0017](../../adr/0017-volume-of-sounds.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 11
- **In parallel with:** 10

## Goal

Window: Volume. In: **Tracks window**, panel and large view.

## Files

Only these may change, plus the dev log `docs/devlog/008-12.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/ui/tracks/{VolumePanel,VolumeDrag}.kt`, `PT/ui/VolumePanelTest.kt`; the files of 06: New `S/ui/tracks/{ToolsMenu,RepeatPanel}.kt`, `PT/ui/RepeatPanelTest.kt`; `S/ui/tracks/{TrackPanel,TracksScreen,TrackWaveform,WaveShape,TrackDialogs}.kt`, `S/ui/Phrases.kt`, `PT/ui/*`, `AT/ui/{Tracks,Autotune,Screenshot}Test.kt`, `screenshots.sha256`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

New screenshots in both sizes, compared by CI. Every control works without dragging, with its spoken label.

## Done when

- [ ] Criteria covered: AC17, AC18, AC20, AC22, AC24
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
