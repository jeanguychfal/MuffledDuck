# Task 008-21: Splices prepared before play

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-21`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0018](../../adr/0018-tempo-by-splices.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 16, 17
- **In parallel with:** 18

## Goal

[`SpliceSearch`](../../adr/0018-tempo-by-splices.md#splices-are-prepared-before-). In: `shared`: `tracks`.

## Files

Only these may change, plus the dev log `docs/devlog/008-21.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `S/tracks/SpliceSearch.kt`, `PT/tracks/SpliceSearchTest.kt`; `S/tracks/TracksController.kt`, `PT/tracks/TracksControllerTest.kt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

See [the section of 0018](../../adr/0018-tempo-by-splices.md#splices-are-prepared-before-). Measure the waits and write them in the dev log: they decide whether task 22 is needed.

## Done when

- [ ] Criteria covered: The waits of the design
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
