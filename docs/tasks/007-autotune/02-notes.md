# Task 007-02: Notes of a recording

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-02`
- **ADR:** [0013](../../adr/0013-autotune-sound.md), "Finding the notes" steps 5 and 6, API (`PitchAnalysis`), Tests
- **Design:** [007](../../design/007-autotune.md), "When there is no clear note"
- **Needs:** 007-01
- **In parallel with:** 04

## Goal

`PitchAnalysis` gives, by steps, the whole `PitchMap` of a sound: marks, notes and how much of it is clear.

## Files

Only these may change, plus the dev log `docs/devlog/007-02.md`.

- Create `tune/include/muffledduck/tune/PitchAnalysis.hpp`, `tune/src/{PitchAnalysis,NoteSplitter}.cpp`, `tune/src/NoteSplitter.hpp`, `tests/tune/{PitchAnalysis,NoteSplitter}Test.cpp`
- Change `tune/CMakeLists.txt`, `tests/CMakeLists.txt`

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Tests: the rows of 0013 on the number of notes and on `clearSeconds`; pitch of each note within 3 cents; pairs 50 and 70 cents apart; a tone of 25 s; `step` and `progress`; a sound that starts to fail

The architect's throwaway prototype may help to understand the ADR, if it still exists: `Tune.hpp` and `Synth.hpp` in `/tmp/claude-0/s/020042404137/scratchpad/arch007/p/`. It is not in the project's style: do not copy it. The ADR wins.
If a threshold of the ADR is not met, compare with the prototype, then stop and report: do not loosen it.
- The two rows added to the ADR's Tests on 2026-12-24: joined scales give one phrase; an "s" of 50 ms still separates two notes.

**First, a leftover of 007-01** (its own commit): the limit of the short gaps added to ADR 0013 after its review, `max(p0, p1) <= 2.5 * min(p0, p1)`, and the row of Tests on the end of a note.
For this, `tune/src/PitchPath.{hpp,cpp}` and `tests/tune/{PitchPath,PeriodMarks}Test.cpp` may also change. An expected value of a phrase's end (0.65 s) may go back down.

**Second leftover** (its own commit), after the octave error that this task found: the new cost of a candidate in step 1, and the octave row of Tests, which replaces the test of the 5 vowels. The end-of-note row is measured against the pitch synthesized.

## Done when

- [ ] Criteria: AC16; the notes of AC3, AC5, AC23.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Moving notes, files, the bridge.
