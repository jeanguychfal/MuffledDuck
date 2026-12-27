# MuffledDuck: notes for Claude sessions

Audio plugin project: portable C++20 DSP libraries + Android app (Kotlin/JNI/Oboe) + desktop CLI.
Read docs/ARCHITECTURE.md and docs/ENGINEERING.md before changing structure.

## Build and test (works in the cloud container)

```bash
cmake --preset dev && cmake --build --preset dev && ctest --preset dev
```

- GoogleTest: CMake uses an installed copy (`apt-get install -y libgtest-dev`) and only downloads it
  when missing. In cloud sessions GitHub archive downloads are blocked, so install the package first.
- The Android APK cannot be built in the container (Android SDK hosts are not allowed). Push the
  branch and check the `Android APK` job of the CI workflow with `gh run list` / `gh run view`.

Test one library: build target `md_tests_<library>`, then `ctest --preset dev -L <library>`.
`python scripts/ci/affected.py` lists what a branch must test. The `dev` preset needs Ninja; on Windows
without it, use `build.bat`.

## Team

Features go through a team of agents, described in docs/team/README.md. `/feature` makes the main session the
Production Manager; the agents are in `.claude/agents/`. No feature code before the Product Owner (the user)
approves its ADR and design doc. A [small change](docs/team/README.md#small-changes) needs neither.

- **One pull request into `main` per usable part**, under 2,000 lines of app code. Never a whole feature of several parts.
- **Test each rule once, at the lowest level**, with a few whole-app tests per feature: docs/ENGINEERING.md, "Test budget".
- Dev logs: about 15 lines.

| Look for | In |
|---|---|
| Vision, features, Product Owner decisions | docs/PRODUCT.md |
| Technical decisions | docs/adr/README.md |
| Designs and UX decisions | docs/design/README.md |
| Task board | docs/tasks/README.md |
| Past work and lessons | docs/devlog/README.md |

## Rules

- C++ coding standard (full version in docs/ENGINEERING.md):
  - class data members: `m_` prefix (`m_phase`), never a trailing `_`
  - no `auto` for simple types; write the type (iterators may use `auto`)
  - braces on every `if`/`else`/`for`/`while`, even one-liners
  - one namespace per module under `muffledduck::`

- Follow SOLID as described in docs/ENGINEERING.md. New plugin = new `plugins/<name>/` library
  implementing `core::IAudioProcessor`, plus tests in `tests/plugins/`.
- Real-time code (`process()` and below): no allocation, locks, I/O, logging or exceptions.
- Warnings are errors in CI. Build with the `dev` preset (also `-Werror`) before pushing.
- **IMPORTANT: CI on a pull request must finish in 5 minutes** (Product Owner, 2026-12-26). Before adding a test or a job, look at the time
  of its job; what does not fit goes to the nightly run, never into the pull request. Details: docs/adr/0020-nightly-checks.md.
- The Android emulator and the Windows tests run only at night. Before merging a change of the JNI, the microphone, the app lifecycle or
  Windows code, run them once: `gh workflow run ci.yml --ref <branch>`.
- Every push to `main` publishes an APK release to the user's phone: work on a branch, merge via PR.
