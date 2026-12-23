# Task 001-01: Growing WAV file and WAV duration

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-01`
- **ADR:** [0004](../../adr/0004-take-recorder.md), sections "API: io/" and "Tests"
- **Design:** none
- **Needs:** none

## Goal

A WAV file that is complete and readable after every append, and a function that reads the length of a WAV file from its headers.

## Files

Only these may change, plus the dev log `docs/devlog/001-01.md`.

- `io/include/muffledduck/io/WavAppender.hpp`: create
- `io/src/WavAppender.cpp`: create
- `io/include/muffledduck/io/WavFile.hpp`: change, add `readWavDuration`
- `io/src/WavFile.cpp`: change
- `io/CMakeLists.txt`: change
- `tests/io/WavAppenderTest.cpp`: create
- `tests/io/WavFileTest.cpp`: change
- `tests/CMakeLists.txt`: change

## To do

1. Implement `io::WavAppender` with the signature and file handling of the ADR (unbuffered, header after the samples, pad byte, sync, 2 GB limit). It must also build on Windows.
2. Implement `io::readWavDuration`.
3. Replace the first comment of `io/CMakeLists.txt`, which says the Android engine does not use this library.

## Done when

- [ ] AC5 (file part): mono 24-bit WAV, no gain or dither
- [ ] AC4, AC14 (file part): the file is whole after every append
- [ ] Unit tests: the rows "Round trip", "Exact values", "Complete at all times" and "Duration" of the ADR test table
- [ ] Reviewer approved, dev log written

## Out of scope

The recorder thread, any change to `writeWav` or `readWav` behavior.
