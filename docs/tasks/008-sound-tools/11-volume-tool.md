# Task 008-11: The Volume tool

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-11`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0017](../../adr/0017-volume-of-sounds.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 09
- **In parallel with:** 10

## Goal

Volume tool. In: `shared`: `tracks`.

## Files

Only these may change, plus the dev log `docs/devlog/008-11.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/tracks/VolumeTool.kt`, `PT/tracks/VolumeToolTest.kt`; `S/tracks/{TracksController,TracksState}.kt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

Follow the table of events of 0017. Bound every typed or dragged value before converting it, and test a huge one: that was the fault found in task 05.

From the reviews of 008-08 and 008-09:

- An edit with no gain, or with a gain of 0, is refused by the library: leave out a sound that stays as it is, and make no edit when none is left. `range` goes from the first gain's start to the last one's end.
- In `PT/tracks/SoundFinderTest.kt`, which is part of this task too: tests that fail when these move: -75 dB, the 10 dB over the noise and the 10 dB under the level of step 4, the window of 20 blocks, `top` from `s`, `floor = m`.

## Done when

- [ ] Criteria covered: AC15, AC16, AC17, AC23
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
