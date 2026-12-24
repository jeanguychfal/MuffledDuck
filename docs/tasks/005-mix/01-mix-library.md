# Task 005-01: Mix library

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-01`
- **ADR:** [0011](../../adr/0011-mix.md), sections "Sound", API (C++, `mix/`), Tests (`md_tests_mix`)
- **Design:** [005](../../design/005-mix.md)
- **Needs:** none

## Goal

The `mix/` library adds sounds at their start and gain, and converts a sound to a higher sample rate.

## Files

Only these may change, plus the dev log `docs/devlog/005-01.md`.

- Create `mix/CMakeLists.txt`, `mix/include/muffledduck/mix/{ResampledSource,MixSource}.hpp`, `mix/src/{ResampledSource,MixSource}.cpp`, `tests/mix/{ResampledSource,MixSource}Test.cpp`
- Change `CMakeLists.txt` (after `edit`), `tests/CMakeLists.txt`, `io/src/WavReader.cpp`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

1. `ResampledSource`, then `MixSource`, with the signatures of the ADR.
2. The 24-bit loop of its own in `WavReader::read`. Same samples as before.

## Done when

- [ ] AC8, AC9, AC12, AC25, for the library
- [ ] The tests that the ADR lists for this part pass
- [ ] Reviewer approved, dev log written

## Out of scope

`MixWriter`, JNI, Kotlin.
