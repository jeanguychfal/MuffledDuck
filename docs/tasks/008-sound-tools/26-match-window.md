# Task 008-26: The window: Match

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-26`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md), [0019](../../adr/0019-automatic-tempo.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 25
- **In parallel with:** nothing

## Goal

Window: **Match**, the menu of the reference, all texts of part 4. In: **Tracks window**, panel, second line.

## Files

Only these may change, plus the dev log `docs/devlog/008-26.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/ui/tracks/MatchRow.kt`, `PT/ui/MatchRowTest.kt`; `S/ui/tracks/{TempoPanel,TracksScreen}.kt`, `S/ui/Phrases.kt`, `PT/ui/*`, `AT/ui/{Tracks,Screenshot}Test.kt`, `screenshots.sha256`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

New screenshots in both sizes, looked at before their hashes are accepted. **Match** works in one tap.

## Done when

- [ ] Criteria covered: AC38, AC41, AC45, AC48, AC51 (but the lines)
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
