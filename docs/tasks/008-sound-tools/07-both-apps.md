# Task 008-07: Repeat complete in both apps

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-07`
- **ADR:** [0016](../../adr/0016-sound-tools.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 008-03, 008-04, 008-06
- **In parallel with:** none

## Goal

Both apps, whole-app tests, documents. In: `android`, `apps/pc`.

## Files

Only these may change, plus the dev log `docs/devlog/008-07.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

`PT/pc/PcTracksTest.kt`, `AD/TracksTest.kt`, `docs/TESTING_ON_PC.md`

## To do

Write the tests first: those that the ADR lists for this part, and the criteria below. The ADR has the API, the rules and the thresholds.

The checks by hand of the PO (AC13) go into `docs/TESTING_ON_PC.md`.

## Done when

- [ ] Criteria covered: AC11, AC12; **AC13 by the PO**
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
