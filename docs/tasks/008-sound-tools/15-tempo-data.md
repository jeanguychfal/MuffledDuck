# Task 008-15: Tempo as data, and project file version 5

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-15`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 13
- **In parallel with:** the end of 12

## Goal

Data: `Track.tempo`, time; file, version 5. In: `shared`: `tracks`, `projects`.

## Files

Only these may change, plus the dev log `docs/devlog/008-15.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

`S/tracks/{Track,TimeLine,Placing,Program,TrackEngine,TrackPlayer,TracksState,ProjectWork,ProjectFiles,ProjectSession}.kt`, `S/projects/{ProjectDocument,ProjectText}.kt`, `F/fakes/FakeTracks.kt`, their tests

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

Files of versions 1 to 4 still open. New members of `TrackEngine` and `MixWriting` get a default body, so that `NativeTrackEngine` still builds until task 16. `TrackPlayer.endTicks` must take the tempo into account too.

## Done when

- [ ] Criteria covered: AC26, AC31, AC32 (drawing), AC34 (file)
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
