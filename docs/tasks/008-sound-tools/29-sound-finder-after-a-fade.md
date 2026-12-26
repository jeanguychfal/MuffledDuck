# Task 008-29: Sounds are found after a fade

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-29`
- **ADR:** [0017](../../adr/0017-volume-of-sounds.md), "Finding the sounds"
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 11
- **In parallel with:** 12, 15

## Goal

The end of a fade is no longer taken for the noise: the new step 2 of the finder.

## Files

Only these may change, plus the dev log `docs/devlog/008-29.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks).

`S/tracks/SoundFinder.kt`, `PT/tracks/SoundFinderTest.kt`, `PT/tracks/NativeVolumeTest.kt`

## To do

Write the tests first: the new rows of the table of ADR 0017 and the limits in its section "Tests", also on the real library. The architect measured with a copy of the finder in Python: measure the rows with fades again with the real Kotlin finder and the real `loudnessOf`, by hand, and give the numbers in the dev log. If they are worse than the table, stop and tell the Production Manager.

The tests of the old step 2 (`top - q`, `q - m`) go with that rule: name each one in the dev log, with what replaces it. A search must stay as quick as before on 31 minutes of sound: give both times.

## Done when

- [ ] Every row of the table of ADR 0017 is a test, or a measurement in the dev log
- [ ] The affected tests pass, without warnings; no other existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Everything else of the Volume tool.
