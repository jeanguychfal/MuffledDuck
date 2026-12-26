# Task 008-13: Volume complete in both apps

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-13`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0017](../../adr/0017-volume-of-sounds.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 20
- **In parallel with:** nothing

## Goal

Both apps. In: `android`, `apps/pc`.

## Files

Only these may change, plus the dev log `docs/devlog/008-13.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

`PT/pc/PcTracksTest.kt`, `AD/TracksTest.kt`, `docs/TESTING_ON_PC.md`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

Whole-app tests on the PC and on the CI phone. AC25 is judged by the PO, by ear, in the review at the end of the feature: list it as not verified.

The device tests and the Windows tests run only at night or by hand ([0020](../../adr/0020-nightly-checks.md)): start a full run on the task branch with `gh api -X POST repos/jeanguychfal/MuffledDuck/actions/workflows/ci.yml/dispatches -f ref=<branch>`, and see every job pass. **The checks of a pull request must stay within 5 minutes:** give the time of each of their jobs before and after, in the dev log.

From the review of 29, also part of this task: in `PT/tracks/SoundFinderTest.kt`, two tests that fail when `b` is left out although `l` and `r` both exist, and when the noise of the last piece is taken in place of the smallest (the piece test with its two pauses swapped).

## Done when

- [ ] Criteria covered: AC23, AC24; **AC25 by the PO**
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
