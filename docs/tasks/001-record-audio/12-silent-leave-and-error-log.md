# Task 001-12: No notice after leaving the app, and a log line for every handled error

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-12`
- **ADR:** [0005](../../adr/0005-recording-in-the-app.md), being amended by the architect for this task
- **Design:** [001-record-audio](../../design/001-record-audio.md), AC45
- **Needs:** 001-09

## Goal

Two decisions of the Product Owner, 2026-12-22:

1. Leaving the app stays silent on return, even when the end of the take could not be saved.
2. "Error handling should log something though, so that one can investigate."

## Files

Listed by the Production Manager once the ADR is amended.

## To do

Written by the Production Manager once the ADR is amended.

## Done when

- [ ] A test shows no notice when the user left the app and the last write failed; the failure is in the log
- [ ] Every handled error of this feature writes a log line, and tests cover the lines written by portable Kotlin code
- [ ] No log call on the audio thread
- [ ] CI passes on the task branch, reviewer approved, dev log written

## Out of scope

Sending logs anywhere, a log file, a log screen.
