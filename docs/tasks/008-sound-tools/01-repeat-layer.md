# Task 008-01: The Repeat edit in the native library

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-01`
- **ADR:** [0016](../../adr/0016-sound-tools.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** none
- **In parallel with:** 02. Not 14: both change `tests/CMakeLists.txt`

## Goal

`RepeatLayer`, the kept joint. In: `edit`.

## Files

Only these may change, plus the dev log `docs/devlog/008-01.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `edit/include/muffledduck/edit/Edit.hpp`, `edit/src/RepeatLayer.{hpp,cpp}`, `C/edit/RepeatLayerTest.cpp`; `edit/include/muffledduck/edit/{EditSession,EditedSound}.hpp`, `edit/src/{EditSession,EditedSound,CutLayer}.cpp`, `edit/src/CutLayer.hpp`, `edit/CMakeLists.txt`, `C/CMakeLists.txt`, `C/edit/EditSessionTest.cpp`, `bridge/include/muffledduck/bridge/TrackSound.hpp`

## To do

Write the tests first: those that the ADR lists for this part, and the criteria below. The ADR has the API, the rules and the thresholds.

The recording is never changed. Follow the order of edits, the joint and the API of 0016 to the letter.

## Done when

- [ ] Criteria covered: AC5, AC6; lengths of AC4
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
