# Task 005-03: Real engine in both apps

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-03`
- **ADR:** [0011](../../adr/0011-mix.md), sections "Sound", API (`MixWriter`, JNI), Tests (`md_tests_bridge`, `NativeMixTest`)
- **Design:** [005](../../design/005-mix.md)
- **Needs:** 005-01, 005-02

## Goal

Both apps write real mixes: `MixWriter`, its JNI, and `NativeMixEngine`.

## Files

Only these may change, plus the dev log `docs/devlog/005-03.md`.

- Create `bridge/include/muffledduck/bridge/MixWriter.hpp`, `bridge/src/MixWriter.cpp`, `bridge/jni/MixJni.cpp`, `S/mix/NativeMixEngine.kt`, `tests/bridge/MixWriterTest.cpp`, `PT/mix/NativeMixTest.kt`
- Change `bridge/CMakeLists.txt`, `tests/CMakeLists.txt`, `apps/pc/native/CMakeLists.txt`, `android/app/src/main/cpp/CMakeLists.txt`, `A/MuffledDuckApplication.kt`, `P/pc/PcApp.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

1. `MixWriter`: one pass at gain 1; if the sum does not fit in 24 bits, stop writing, measure the rest, write again turned down.
2. `MixJni.cpp` and `NativeMixEngine`, as `ImportJni.cpp` and `NativeImportEngine`.
3. Give the engine to both apps.

## Done when

- [ ] AC8 to AC13, AC17, AC24, AC25
- [ ] The tests that the ADR lists for this part pass
- [ ] Reviewer approved, dev log written

## Out of scope

Screens.
