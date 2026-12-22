# Task 001-10: Fix the analysis thread that can hang on stop

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-10`
- **ADR:** none, bug fix. Threads: [ARCHITECTURE.md](../../ARCHITECTURE.md), "Threads of the tuner"
- **Design:** none
- **Needs:** none

## Goal

`AnalysisEngine::stopThread()` always returns. Today it can wait forever, which would freeze the `audio-control` thread. Recording
stops the microphone for every playback, so the bug becomes much more likely.

**Cause:** in `runThread()`, the thread checks `m_threadRunning`, then loads `m_wakeups`. If `stopThread()` runs entirely between the two, the
thread loads the counter that was already increased, finds no audio, and waits on it with nobody left to wake it.

## Files

Only these may change, plus the dev log `docs/devlog/001-10.md`.

- `engine/src/AnalysisEngine.cpp`: change
- `tests/engine/AnalysisEngineTest.cpp`: change

## To do

1. Write a test that shows the hang before the fix, for example many quick starts and stops. A hang must fail the test, not block the run.
2. Fix it without adding a lock or a system call to the audio thread.

## Done when

- [ ] The new test hangs or fails without the fix, and passes with it. If it only does so sometimes, the dev log gives the counts
- [ ] `AnalysisEngine.StopsWhileWaitingForAudio` passes 200 times in a row under ThreadSanitizer
- [ ] Reviewer approved, dev log written

## Out of scope

Any other change to the analysis.
