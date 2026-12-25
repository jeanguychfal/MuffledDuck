# Task 008-23: Beat library, and the `match` command

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-23`
- **ADR:** [0019](../../adr/0019-automatic-tempo.md), and the tasks of [0016](../../adr/0016-sound-tools.md#tasks)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 008-14
- **In parallel with:** tasks of part 1 that do not change `tests/CMakeLists.txt`

## Goal

`beat`: rises, beats, match; `muffledduck match` ([0019](../../adr/0019-automatic-tempo.md)). In: New library `beat`; `apps/cli`.

## Files

Only these may change, plus the dev log `docs/devlog/008-23.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

New `beat/`, `C/beat/{Rises,Beats,Match}Test.cpp`, `apps/cli/MatchCommand.cpp`; `CMakeLists.txt`, `C/CMakeLists.txt`, `apps/cli/{CMakeLists.txt,Commands.hpp,main.cpp}`

## To do

Write the tests first: those that the ADR lists for this part, and the criteria below. The ADR has the API, the rules and the thresholds.

The architect's throwaway prototype may help, if it still exists: `/tmp/claude-0/s/880003787512/scratchpad/008-proto`. It is not in the project's style: do not copy it. The ADR wins. If a figure of the ADR is not met, compare with the prototype, then stop and report: do not loosen it.

The Production Manager runs the command on real recordings after the merge. **No recording, nor anything made from one, goes into git, CI or a dev log.**

From the review of 008-14: the code that writes the files (`writeTrialFiles`) has no automated test. If one needs files outside the list above, say so in the dev log and check it by hand.

## Done when

- [ ] Criteria covered: AC39, AC42 (60 and 120), AC43, AC44, AC40 (what stays in place), AC48 and AC49 (lines and BPM used); **[files for the PO](../../adr/0019-automatic-tempo.md#the-trial-together-with-that-of-task-14)**
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
