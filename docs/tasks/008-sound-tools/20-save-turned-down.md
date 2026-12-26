# Task 008-20: Save this sound turned down when it is too loud

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-20`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0017](../../adr/0017-volume-of-sounds.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 10, 12
- **In parallel with:** nothing

## Goal

[*Save this sound* turned down](../../adr/0016-sound-tools.md#save-this-sound-turned-down). In: `shared`: `tracks`; second line.

## Files

Only these may change, plus the dev log `docs/devlog/008-20.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

`S/tracks/{ProjectSession,ProjectWork,TracksState}.kt`, `S/ui/Phrases.kt`, `S/ui/tracks/TracksScreen.kt`, `PT/tracks/{ProjectWork,ProjectWindow}Test.kt`, `PT/projects/NativeProjectsTest.kt`, `PT/ui/VolumePanelTest.kt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

See [the section of 0016](../../adr/0016-sound-tools.md#save-this-sound-turned-down). The criteria of 006 named above must still hold.

From the review of 12, also part of this task:

- `PT/tracks/VolumeToolTest.kt`: two previews and two releases on one selection, without selecting again. Today a preview that counts its own earlier edit twice passes every test.
- `waitUntil` of Compose 1.7.3 never times out on the PC: one shared helper that gives up, used in `PT/ui/{TracksScreen,AutotunePanel,EditTab}Test.kt` and `PT/pc/PcWindowTest.kt`, and a line on it in `docs/ENGINEERING.md`, with the other rules on tests.

## Done when

- [ ] Criteria covered: AC21 (save); AC17 and AC20 of 006
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
