# Task 008-06: The window: Tools and Repeat

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-06`
- **ADR:** [0016](../../adr/0016-sound-tools.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 008-05
- **In parallel with:** 04

## Goal

Window: Tools, Repeat, texts of part 1. In: **Tracks window**, panel and large view.

## Files

Only these may change, plus the dev log `docs/devlog/008-06.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/ui/tracks/{ToolsMenu,RepeatPanel}.kt`, `PT/ui/RepeatPanelTest.kt`; `S/ui/tracks/{TrackPanel,TracksScreen,TrackWaveform,WaveShape,TrackDialogs}.kt`, `S/ui/Phrases.kt`, `PT/ui/*`, `AT/ui/{Tracks,Autotune,Screenshot}Test.kt`, `screenshots.sha256`

## To do

Write the tests first: those that the ADR lists for this part, and the criteria below. The ADR has the API, the rules and the thresholds.

**Volume** and **Tempo** are absent from the menu and the panel until their parts are built. The waveform loses no height.

From task 05: `TracksState.autotuneOpen` is now derived from `tool`. Use `tool` in the window; if nothing else reads `autotuneOpen`, remove it (`S/tracks/TracksState.kt`, and the tests that read it, may change for this only). A command that changes nothing also closes the tool, as the ADR's table says.

## Done when

- [ ] Criteria covered: AC1, AC2, AC3, AC7, AC12
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
