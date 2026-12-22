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
approves its ADR and design doc.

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
- Every push to `main` publishes an APK release to the user's phone: work on a branch, merge via PR.
