# Task 003-02: The edit library

- **Feature branch:** `feature/003-waveform-editing`
- **Task branch:** `task/003-waveform-editing-02`
- **ADR:** [0008](../../adr/0008-edit-library.md), all of it
- **Design:** AC9, AC16 to AC19, AC21 of the [design](../../design/003-waveform-editing.md)
- **Needs:** 003-01

## Goal

Trim, cut, fade in, fade out, undo and the peaks of the waveform, in a new library `edit/` that depends on `core` only.

## Files

Only these may change, plus the dev log `docs/devlog/003-02.md`.

- `edit/CMakeLists.txt`, `edit/include/muffledduck/edit/{EditSession,Peaks}.hpp`, `edit/src/{EditSession,Peaks,TrimLayer,CutLayer,FadeLayer}.cpp` and the headers of the layers, `tests/edit/{EditSession,Peaks}Test.cpp`: create
- `CMakeLists.txt`, `tests/CMakeLists.txt`: change

## To do

1. CMake target and `md_tests_edit`, as the other libraries. Check that `scripts/ci/affected.py` picks the library up.
2. The three layers, private, following the table "What each edit computes" to the letter.
3. `EditSession` and `peaksOf`.

## Done when

- [ ] Every `edit` row of ADR 0008's test table, also at 44.1 kHz
- [ ] Samples outside the blends are equal with `==`, not nearly equal
- [ ] No file, no thread and no UI in the library
- [ ] Reviewer approved, dev log written

## Out of scope

JNI, files, Kotlin.
