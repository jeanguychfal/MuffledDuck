# Task 002-01: Size and drawing check on Windows

- **Feature branch:** `feature/002-pc-shared-screens`
- **Task branch:** `task/002-pc-shared-screens-01`
- **ADR:** [0006](../../adr/0006-pc-app-build-and-shared-ui.md), sections "Versions" (table), "Building in the container", "CI", "Package" and "The two unknowns: first task"
- **Design:** none
- **Needs:** none

## Goal

Measure the two unknowns of ADR 0002, package size and smoothness of the live spectrum, with the real PC build files. Everything else waits for the result.

## Files

Only these may change, plus the dev log `docs/devlog/002-01.md`. The short names (`A/`, `S/`, `F/`, `P/`, `PT/`, `AT/`) are explained at the
top of [ADR 0006, Tasks](../../adr/0006-pc-app-build-and-shared-ui.md#tasks).

- Create `apps/pc/settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `src/main/kotlin/spike/{Main,SpectrumCopy}.kt`
- Change `.github/workflows/ci.yml`, `scripts/ci/affected.py`, `.gitignore`

## To do

1. Create the Gradle build of `apps/pc` with the versions of the ADR and the `-Pmd.noGoogle` property.
2. Write the spike app: it draws the phone's spectrum and spectrogram (temporary copy) from a made-up signal, measures as the ADR says, prints the figures and closes by itself.
3. Add the CI jobs `pc-linux` and `pc-windows`, the `scope` input and the `pc` output of `affected.py`, with the triggers of the ADR's table. Do not make `release` depend on `pc-windows` yet: that is task 9.
4. Print all figures in the job log, and one picture of the window as base64, as the existing jobs do.
5. Start the Windows check yourself: `gh workflow run` may be refused in this session; then use `gh api -X POST repos/jeanguychfal/MuffledDuck/actions/workflows/ci.yml/dispatches -f ref=<branch> -f 'inputs[scope]=pc-windows'`. Repeat a failed measurement once.

## Done when

- [ ] AC33: size of the zip and of the folder, on Windows
- [ ] AC11: gaps between frames, four runs, on Windows
- [ ] AC31 (part): the packaged app starts with the reduced `PATH` and no `JAVA_HOME`
- [ ] AC37 (part): `pc-linux` builds
- [ ] The dev log holds a table of the measured figures, the renderer used, the number of cores and the duration of the `pc-windows` job, copied from the log with the run's address
- [ ] `affected.py`: `apps/pc/` gives `pc=true` and not `apps=true`; the other outputs are unchanged
- [ ] Reviewer approved, dev log written

## Out of scope

The real application, the native library, any change to `android/`. If a limit is missed, report the figures: do not optimize on your own.
