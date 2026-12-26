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

From the review of 008-06, in `PT/ui/RepeatPanelTest.kt`, which is part of this task too: the shown "One every" confirmed unchanged for a part of 96 123 frames changes nothing; **Repeat** is disabled in the menu and beside **Unselect** when `canRepeat` is false; the typed dialog does not come back after the tool was closed. Indent `openAutotune()` at `PT/ui/TracksScreenTest.kt:1250`.

A race that makes CI fail at random, already on `main` (review of 008-04, in `docs/devlog/008-04.md`): in `AT/ui/ScreenshotTest.kt`, which is part of this task too, `captureNotes` must wait for `finding == null` **and** the autotune of the current track before it acts. Not in the tests where no note is found: they never get an autotune. No picture changes.

The device tests are compiled and run only by a full CI run: start one on the task branch with `gh api -X POST repos/jeanguychfal/MuffledDuck/actions/workflows/ci.yml/dispatches -f ref=<branch>`, and see the emulator and Windows jobs pass.

## Done when

- [ ] Criteria covered: AC11, AC12; **AC13 by the PO**
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
