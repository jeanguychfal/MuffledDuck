# Task 008-09: Volume as data, the sound finder, project file version 4

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-09`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0017](../../adr/0017-volume-of-sounds.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 07
- **In parallel with:** 08

## Goal

Data: gains, shapes, `SoundFinder`; file, version 4. In: `shared`: `tracks`, `projects`.

## Files

Only these may change, plus the dev log `docs/devlog/008-09.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/tracks/{Loudness,SoundFinder}.kt`, `PT/tracks/SoundFinderTest.kt`; `S/edit/FrameRange.kt`, `S/tracks/{Track,Shapes,EditedTime,TrackEngine,TracksController}.kt` (`when` only in the last), `S/projects/ProjectText.kt`, `F/fakes/FakeTracks.kt`, `PT/tracks/ShapesTest.kt`, `PT/projects/ProjectTextTest.kt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

Files of versions 1 to 3 still open. New members of `TrackEngine` get a default body, so that `NativeTrackEngine` still builds until task 10.

From the review: steps 2, 4 and 5 of [Finding the sounds](../../adr/0017-volume-of-sounds.md#finding-the-sounds-soundfinder) are corrected (when there is no noise at all; runs under 5 blocks). Follow them, and add the new rows of its table and of its tests. The tests that held the old step 2 and the 0.03 s change with the rule: say which in the dev log.

## Done when

- [ ] Criteria covered: AC14, AC15 (rules), AC22, AC23 (file, order)
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
