# Task 007-03: Moving the notes

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-03`
- **ADR:** [0013](../../adr/0013-autotune-sound.md), "Moving them", "Why the criteria are exact", API (`TunedSource`), Tests
- **Design:** [007](../../design/007-autotune.md), "What to expect, honestly"
- **Needs:** 007-02
- **In parallel with:** 04, 06, 07

## Goal

`TunedSource` is a sound with its notes moved: same length, same timbre, and the same samples whatever the order of reading.

## Files

Only these may change, plus the dev log `docs/devlog/007-03.md`.

- Create `tune/include/muffledduck/tune/TunedSource.hpp`, `tune/src/TunedSource.cpp`, `tests/tune/TunedSourceTest.cpp`
- Change `tune/CMakeLists.txt`, `tests/CMakeLists.txt`

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Tests: the other rows of 0013; each refusal of the constructor

The architect's throwaway prototype may help to understand the ADR, if it still exists: `Tune.hpp` and `Synth.hpp` in `/tmp/claude-0/s/020042404137/scratchpad/arch007/p/`. It is not in the project's style: do not copy it. The ADR wins.
If a threshold of the ADR is not met, compare with the prototype, then stop and report: do not loosen it.
- Clicks: keep to the cases of the ADR. Jumps of up to 7 semitones moved by 5 reach 1.22 times, against a limit of 1.2: known, and not to be tested.

## Done when

- [ ] Criteria: AC3, AC5 to AC8, AC11, AC27, AC28 on the C++ side.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Keys, strength, files, `MixWriter`.
