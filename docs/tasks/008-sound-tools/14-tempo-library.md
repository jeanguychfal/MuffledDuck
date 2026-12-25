# Task 008-14: Tempo library, and the `stretch` command

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-14`
- **ADR:** [0018](../../adr/0018-tempo-by-splices.md), and the tasks of [0016](../../adr/0016-sound-tools.md#tasks)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** none
- **In parallel with:** 02. Not 01: both change `tests/CMakeLists.txt`

## Goal

`TempoSource`, and `muffledduck stretch` ([0018](../../adr/0018-tempo-by-splices.md)). In: New library `tempo`; `apps/cli`.

## Files

Only these may change, plus the dev log `docs/devlog/008-14.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `tempo/`, `C/tempo/TempoSourceTest.cpp`, `apps/cli/StretchCommand.cpp`; `CMakeLists.txt`, `C/CMakeLists.txt`, `apps/cli/{CMakeLists.txt,Commands.hpp,main.cpp}`

## To do

Write the tests first: those that the ADR lists for this part, and the criteria below. The ADR has the API, the rules and the thresholds.

Also write the files so that `match` (task 23) can use the same code: shared in `apps/cli/`, not copied ([0019](../../adr/0019-automatic-tempo.md#what-parts-1-to-3-prepare)).

The architect's throwaway prototype may help, if it still exists: `/tmp/claude-0/s/880003787512/scratchpad/008-proto`. It is not in the project's style: do not copy it. The ADR wins. If a threshold of the ADR is not met, compare with the prototype, then stop and report: do not loosen it.

The Production Manager runs the command on real recordings after the merge. **No recording, nor anything made from one, goes into git, CI or a dev log.**

## Done when

- [ ] Criteria covered: AC26 (length), AC27, AC28, AC32 (distance); **[files for the PO](../../adr/0018-tempo-by-splices.md#the-po-listens-task-14-before-any-tempo-screen)**
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
