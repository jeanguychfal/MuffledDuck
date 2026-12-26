# 0020: A pull request is checked in 5 minutes; the slow checks run at night

- **Status:** Accepted (Product Owner, 2026-12-26)
- **Date:** 2026-12-26
- **Feature:** project
- **Design doc:** none

## Context

The Product Owner wants CI to take less than 5 minutes. A pull request took 23, and the merge ran everything a second time.
Measured on runs 51857437421 and 51860079804:

| Job | Time | Of which |
|---|---|---|
| `pc-windows` | 22 to 23 min | Tests: 18 min. The same tests take 3.5 min on the Linux machine |
| `android-emulator` | 8 min | Its 44 tests: 3 min; the start of the emulator and the build: 5 min |
| `core`, Windows | 6.5 min | Tests: 2.5 min |
| `pc-linux` | 4.5 to 6 min | Tests: 3.5 min |
| `android` | 4 to 4.5 min | |
| `core`, Linux | 2 to 2.5 min | |

## Decision

- **Pull request into `main`:** Linux C++ (GCC and Clang), the Android JVM tests and the APK (one machine each since feature 008), the PC tests on Linux (three machines, two before feature 008), and the PC app
  built, packaged and started on Windows. **The limit is 5 minutes: a check that does not fit goes to the night.**
- **Every night, if `main` changed:** the same, plus the Android emulator, the C++ tests on Windows and the PC tests on Windows. A failure opens
  an issue. The same run can be started by hand on any branch.
- **Push to `main`:** builds and publishes. It repeats no test: the pull request ran them.

Considered: the emulator on two machines (its start and build alone take 5 minutes), and keeping it on pull requests (8 minutes).

## Consequences

- **A fault that shows only on Windows or on Android itself can be released before the night finds it.** Until this decision, the emulator had
  failed in about 25 runs, some by chance or on purpose, and the Windows jobs in 13 (PC app) and 6 (C++). So the night's run is started by
  hand before the merge of a change of the JNI, the microphone, the app lifecycle or Windows code.
- The rule of `main` still names `Core (Windows MSVC)` and `Android emulator (device tests)`. GitHub counts a job skipped by its `if` as passed.
  This is why `core-windows` is a job of its own: a skipped matrix has no name per machine, and the rule would wait for ever.
- Two pull requests that pass alone can fail together. The night finds it, not the push to `main`.
- GitHub stops the schedule of a public repository after 60 days without activity.
