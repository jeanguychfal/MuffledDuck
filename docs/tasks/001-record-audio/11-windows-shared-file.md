# Task 001-11: Let a growing WAV file be read on Windows

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-11`
- **ADR:** [0004](../../adr/0004-take-recorder.md), "Surviving a kill": the file is a complete WAV at all times
- **Design:** none
- **Needs:** none

## Goal

The Windows build passes its tests. It fails today (CI run 51135189149) in four tests: `WavAppender.FileIsCompleteAfterEveryAppend`,
`WavAppender.ReplacesAnExistingFile`, `WavAppender.AMovedAppenderGoesOnWithTheSameFile` and `TakeRecorder.WritesTheFileWhileTheTakeGoesOn`.

**Cause:** `_wfopen_s` opens the file without sharing, so nobody can read it while the appender holds it. Windows also refuses to delete a
file that is still open, which some tests do at their end.

## Files

Only these may change, plus the dev log `docs/devlog/001-11.md`.

- `io/src/WavAppender.cpp`: change
- `tests/io/WavAppenderTest.cpp`: change
- `tests/engine/TakeRecorderTest.cpp`: change

## To do

1. On Windows, open the file so that others can read it, but not write to it (`_wfsopen`).
2. In the tests, close the appender or finish the take before deleting its file. Check every test, not only the four.

## Done when

- [ ] "Core (Windows MSVC)" passes in a CI run started by hand on the task branch
- [ ] No test is weakened, skipped or removed on Windows
- [ ] Reviewer approved, dev log written

## Out of scope

Behavior on Linux and Android.
