# Task 007-01: Marks of the periods

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-01`
- **ADR:** [0013](../../adr/0013-autotune-sound.md), "Finding the notes" steps 1 to 4, API, Tests (the two files of `tests/support`)
- **Design:** none
- **Needs:** none
- **In parallel with:** 04

## Goal

The new `tune` library finds the period path of a sound and one mark for each period, and splits phrases at attacks. The synthetic sounds and the pitch meter of all later tests are written here first. Nothing uses the library yet.

## Files

Only these may change, plus the dev log `docs/devlog/007-01.md`.

- Create `tune/CMakeLists.txt`, `tune/include/muffledduck/tune/PitchMap.hpp`, `tune/src/{PitchPath,PeriodMarks}.{hpp,cpp}`, `tests/support/{MelodySynth,PitchMeter}.hpp`, `tests/tune/{PitchPath,PeriodMarks}Test.cpp`
- Change `CMakeLists.txt` (after `mix`), `tests/CMakeLists.txt` (`md_tests_tune`, which also sees `tune/src`)

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Tests: the meter on every synthetic sound, within 5 cents; no octave error for 5 vowels, E2 to B♭5; white noise and silence without a mark; marks on a steady tone within 0.5% of a period: of the known ones up to 441 Hz, of the mark before above; 80 plucks found, no false attack for voice and sax

The architect's throwaway prototype may help to understand the ADR, if it still exists: `Tune.hpp` and `Synth.hpp` in `/tmp/claude-0/s/020042404137/scratchpad/arch007/p/`. It is not in the project's style: do not copy it. The ADR wins.
If a threshold of the ADR is not met, compare with the prototype, then stop and report: do not loosen it.

Added on 2026-12-24, after a finding of this task (ADR 0013, end of step 2): `PathFrame` gets `lowest`, and `findPath()` fills short gaps between two joined notes. With its test.

## Done when

- [ ] The tests above pass
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Notes, moving them, the bridge.
