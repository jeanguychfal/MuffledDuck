# Task 010-06: Marks in the project

- **Feature branch:** `feature/010-tempo-marks-keep-marks`
- **Task branch:** `task/010-tempo-marks-06`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), section 4 and task 3.1
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Marks"
- **Needs:** 010-04
- **In parallel with:** 010-05

## Goal

Marks are found again in a saved project, after *Save this sound* and after a crash.

## Files

Only these may change, plus the dev log `docs/devlog/010-06.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/projects/{ProjectText,ProjectDocument}.kt`, `S/tracks/{ProjectWork,ProjectFiles,ProjectSession}.kt`: change; `saved()` in `S/tracks/TracksController.kt`, which drops the marks until this task
- `PT/tracks/`, `PT/projects/`: tests

## To do

1. Tests first.
2. The key `marks=`, in the versions of today: no new version. Checked as an edit is; at most 1000.
3. A changed mark makes the project unsaved. The safety copy has the marks.
4. *Save this sound* keeps the marks of its track, where they are heard.

## Done when

- [ ] AC18
- [ ] A file with marks read by the rules of version 5 gives the same tracks
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The count (slice 8), evening (slice 7).
