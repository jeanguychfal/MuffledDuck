# Task 008-08: The Volume edit and the loudness of a sound

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-08`
- **ADR:** [0016](../../adr/0016-sound-tools.md), [0017](../../adr/0017-volume-of-sounds.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 01. It shares no file with 04 and 07, so it does not wait for them
- **In parallel with:** 09

## Goal

`GainLayer`, `LoudnessMeter` ([0017](../../adr/0017-volume-of-sounds.md)). In: `edit`.

## Files

Only these may change, plus the dev log `docs/devlog/008-08.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `edit/src/GainLayer.{hpp,cpp}`, `edit/include/muffledduck/edit/LoudnessMeter.hpp`, `edit/src/LoudnessMeter.cpp`, `C/edit/{GainLayer,LoudnessMeter}Test.cpp`; `edit/include/muffledduck/edit/Edit.hpp`, `edit/src/EditSession.cpp`, `edit/CMakeLists.txt`, `C/CMakeLists.txt`

## To do

Write the tests first: those that the ADRs list for this part, and the criteria below. The ADRs have the API, the rules and the thresholds.

The recording is never changed. `GainLayer` leaves every sample outside its ranges identical.

## Done when

- [ ] Criteria covered: AC19
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
