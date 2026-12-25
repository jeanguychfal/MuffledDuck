# Task 008-28: Automatic tempo complete in both apps

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-28`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md), [0019](../../adr/0019-automatic-tempo.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 27
- **In parallel with:** nothing

## Goal

Both apps. In: `android`, `apps/pc`.

## Files

Only these may change, plus the dev log `docs/devlog/008-28.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

`PT/pc/PcTracksTest.kt`, `AD/TracksTest.kt`, `docs/TESTING_ON_PC.md`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

Whole-app tests on the PC and on the CI phone. AC52 is judged by the PO in the review at the end of the feature: list it as not verified.

## Done when

- [ ] Criteria covered: AC50, AC51; **AC52 by the PO**
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
