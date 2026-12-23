# Task 002-02: Phone baseline before anything moves

- **Feature branch:** `feature/002-pc-shared-screens`
- **Task branch:** `task/002-pc-shared-screens-02`
- **ADR:** [0006](../../adr/0006-pc-app-build-and-shared-ui.md), section "Phone baseline (AC1, AC3)"
- **Design:** none
- **Needs:** none

## Goal

Fix what the phone looks like today, so that any later change is seen by CI.

## Files

Only these may change, plus the dev log `docs/devlog/002-02.md`. The short names (`A/`, `S/`, `F/`, `P/`, `PT/`, `AT/`) are explained at the
top of [ADR 0006, Tasks](../../adr/0006-pc-app-build-and-shared-ui.md#tasks).

- Create `android/app/src/test/screenshots.sha256`, `android/app/src/test/resources/v1/settings.preferences_pb`, `AT/settings/SettingsFileTest.kt`
- Change `AT/ui/ScreenshotTest.kt`, `.github/workflows/ci.yml`

## To do

1. Add the missing screenshots of the ADR's list to `ScreenshotTest.kt`, on the current code. Existing screenshots do not change.
2. Get the hashes from CI, not from this container. Take them from two runs and check that they agree.
3. Add `sha256sum -c` to the `android` job. It must also fail when a screenshot is missing or when one has no hash.
4. Create the old settings file with the current code, and the JVM test that reads it.

## Done when

- [ ] AC1 (baseline)
- [ ] AC3 (settings part)
- [ ] The check fails if one hash is changed by hand: show it once in a CI run or by running the same command locally
- [ ] The `Android APK` job passes on the pushed branch
- [ ] Reviewer approved, dev log written

## Out of scope

Any change to the app's own code.
