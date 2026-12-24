# Task 003-01: Read and write WAV files in blocks

- **Feature branch:** `feature/003-waveform-editing`
- **Task branch:** `task/003-waveform-editing-01`
- **ADR:** [0008](../../adr/0008-edit-library.md), sections API and Tests (`core`, `io`)
- **Design:** none
- **Needs:** none

## Goal

A stored sound can be read anywhere through `core::ISampleSource`, and a long file can be written without syncing the disk at every block.

## Files

Only these may change, plus the dev log `docs/devlog/003-01.md`.

- `core/include/muffledduck/core/ISampleSource.hpp`, `io/include/muffledduck/io/WavReader.hpp`, `io/src/WavReader.cpp`, `io/src/WavFormat.hpp`, `tests/io/WavReaderTest.cpp`: create
- `io/src/WavFile.cpp`, `io/src/WavAppender.cpp`, `io/include/muffledduck/io/WavAppender.hpp`, `core/CMakeLists.txt`, `io/CMakeLists.txt`, `tests/CMakeLists.txt`, `tests/io/WavAppenderTest.cpp`: change

## To do

1. `core::ISampleSource`, as in the ADR.
2. `io::WavReader`. Its parsing and decoding are those of `WavFile.cpp`, moved to `WavFormat.hpp` and shared, not copied. `readWav` behaves as before.
3. `WavAppender::Sync` and the public `sync()`. The default keeps the behavior of a take.

## Done when

- [ ] `WavReader` meets every line of the `io` row of ADR 0008's test table
- [ ] A take is written exactly as before: existing `WavAppender` and `TakeRecorder` tests pass unchanged
- [ ] Reviewer approved, dev log written

## Out of scope

The edits. Any change to recording.
