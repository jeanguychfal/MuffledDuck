# Task 001-02: Take recorder fed by the microphone stream

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-02`
- **ADR:** [0004](../../adr/0004-take-recorder.md), sections "Decision", "API: audio/", "API: engine/" and "Tests"
- **Design:** none
- **Needs:** 001-01

## Goal

A sink that keeps the peak level and, during a take, writes the sound to a WAV file from its own thread, beside the tuner analysis.

## Files

Only these may change, plus the dev log `docs/devlog/001-02.md`.

- `audio/include/muffledduck/audio/SplitSink.hpp`: create
- `audio/CMakeLists.txt`: change, only if the header must be listed
- `engine/include/muffledduck/engine/TakeRecorder.hpp`: create
- `engine/src/TakeRecorder.cpp`: create
- `engine/include/muffledduck/engine/TunerService.hpp`: change
- `engine/src/TunerService.cpp`: change
- `engine/CMakeLists.txt`: change
- `tests/engine/TakeRecorderTest.cpp`: create
- `tests/CMakeLists.txt`: change

## To do

1. Implement `audio::SplitSink`, and the optional `tap` of `TunerService`.
2. Implement `engine::TakeRecorder` with every rule of "Rules for the implementation". Link `muffledduck::io` as `PRIVATE`.

## Done when

- [ ] AC6, AC17: no sound is skipped or repeated; a full ring ends the take
- [ ] AC13, AC15, AC20 (native part)
- [ ] `onAudio` allocates nothing, takes no lock and makes no system call
- [ ] The CLI and the desktop app build unchanged
- [ ] Unit tests: the rows "Continuity" to "Split" of the ADR test table. `SplitSink` is tested in `TakeRecorderTest.cpp`
- [ ] Reviewer approved, dev log written

## Out of scope

JNI and Android code.
