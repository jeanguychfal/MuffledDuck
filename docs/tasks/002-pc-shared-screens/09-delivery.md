# Task 002-09: Smoke tests, release and documentation

- **Feature branch:** `feature/002-pc-shared-screens`
- **Task branch:** `task/002-pc-shared-screens-09`
- **ADR:** [0006](../../adr/0006-pc-app-build-and-shared-ui.md), sections "CI" and "Package"; [0007](../../adr/0007-pc-audio-and-adapters.md), section "Tests" (last CI row)
- **Design:** [design](../../design/002-pc-shared-screens.md): "Download and start"; AC18, AC26, AC31 to AC35
- **Needs:** 002-08

## Goal

The PO can download the Windows zip from GitHub, and CI proves that it starts, records and closes.

## Files

Only these may change, plus the dev log `docs/devlog/002-09.md`. The short names (`A/`, `S/`, `F/`, `P/`, `PT/`, `AT/`) are explained at the
top of [ADR 0006, Tasks](../../adr/0006-pc-app-build-and-shared-ui.md#tasks).

- Create `apps/pc/icon.ico`, `scripts/pc/smoke-test.ps1`
- Change `.github/workflows/ci.yml`, `apps/pc/build.gradle.kts`, `docs/ARCHITECTURE.md`, `docs/TESTING_ON_PC.md`, `docs/PIPELINE.md`, `README.md`

## To do

1. Write `smoke-test.ps1` with the checks of the ADR, run on the packaged app in `pc-windows`.
2. Attach the zip and the design's text to the release; `release` needs `pc-windows`. The APK's name and address do not change.
3. Icon: drawn from the phone's launcher icon.
4. Update `ARCHITECTURE.md`, `PIPELINE.md`, `TESTING_ON_PC.md` and `README.md`. `TESTING_ON_PC.md` gets the list of checks by hand marked PC in the design. `PIPELINE.md` says how to update `screenshots.sha256` when a later feature changes a screen on purpose.

## Done when

- [ ] AC18, AC26, AC31, AC33, AC34, AC35
- [ ] The `release` job cannot run on a branch: the reviewer reads it line by line, and the dev log says it was not run
- [ ] `pc-windows` passes on the pushed branch
- [ ] Reviewer approved, dev log written

## Out of scope

Removing the Dear ImGui app.
