# Task 011-01: The engine that matches line by line

- **Feature branch:** `feature/011-match-lines-hear`
- **Task branch:** `task/011-match-lines-01`
- **ADR:** [0024](../../adr/0024-match-lines.md), task 1
- **Design:** [011-match-lines](../../design/011-match-lines.md)
- **Needs:** nothing
- **In parallel with:** 011-02

## Goal

`matchLines` puts the known beats of a track on the lines of a leader, with the gentlest stretch, and `muffledduck-cli match` writes the result as a WAV: the first thing to listen to.

## Files

Only these may change, plus the dev log `docs/devlog/011-01.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `beat/`, `tests/beat/`, `bridge/jni/BeatJni.cpp`, `apps/cli/MatchCommand.cpp` and what it needs, CMake lists: change
- `S/tracks/{BeatEngine,NativeBeatEngine}.kt`, `FX/` `FakeBeats.kt`, `PT/tracks/NativeBeatsTest.kt`: change

## To do

1. Tests first.
2. `matchLines`, `apartFrom`, `known`, `alongLines` as in the ADR, "The rule" and "API". `match` without `alongLines` gives the same results as before, `==`.
3. `kTightness` from 400 to 100, with a test of a sound whose count slips at 400.
4. JNI and the Kotlin interface: read in the same order on both sides.
5. The CLI: a leader and one or more tracks, each written bent as a WAV, and in a few words what was done: BPM, largest stretch, beats left out.

## Done when

- [ ] AC1, AC2, AC6, AC7 and AC8 at the level of `beat`, in 1 s in a debug build
- [ ] The CLI writes a bent WAV of each track of a made example, and the beats are on the lines in the sound
- [ ] The affected tests pass, without warnings; no test is weakened; a test goes only with the rule that it checks, and the dev log names it
- [ ] Reviewer approved, dev log written

## Out of scope

The app: 011-02 and 011-03.
