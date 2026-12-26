# 0001: Branches test only what changed; pull requests into main test everything

- **Status:** Accepted (Product Owner, 2026-12-22). What a pull request and `main` run is replaced by [0020](0020-nightly-checks.md)
- **Date:** 2026-12-22
- **Feature:** project
- **Design doc:** none

## Context

The repository is private, so CI uses a limited number of free minutes. Every push used to build on three
platforms and build the APK. The team will push many small task branches.

## Options

| Option | For | Against |
|---|---|---|
| Run everything on every push | Simple | Uses the minutes fastest |
| GitHub `paths:` filters | No script | Does not know library dependencies: a `dsp` change would skip the `engine` tests |
| Script that reads the CMake files | Follows dependencies, needs no upkeep for a new library | One script to maintain |

## Decision

- **Push to a branch:** Linux GCC only, on the changed libraries and those that depend on them. The Android
  job runs only if `android/` changed. Documentation alone builds nothing.
- **Pull request into `main`, push to `main`, manual run:** everything, on every platform and the emulator.
- Task pull requests go into a feature branch and trigger no run of their own.
- A shared build file or an unknown file counts as "everything changed" for the C++ code.

`scripts/ci/affected.py` makes the choice. It compares the whole branch with `main`, not only the last push,
so a failure cannot be hidden by a later commit.

## Tests

Unit tests are split into one program per library, `md_tests_<library>`, with the library as CTest label.

## Consequences

- A C++ change that breaks only Windows, Clang or the Android build is found on the pull request into `main`,
  not on the task branch.
- `audio/` has no tests of its own: they are in `tests/engine/`, which runs when `audio/` changes.
