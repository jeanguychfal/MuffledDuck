# Task 010-19: Sections in the project

- **Feature branch:** `feature/010-tempo-marks-sections`
- **Task branch:** `task/010-tempo-marks-19`
- **ADR:** [0023](../../adr/0023-sections.md), "*Save this sound*", "File", task 9a.3
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Sections"
- **Needs:** 010-17
- **In parallel with:** 010-20

## Goal

A track with sections is found again in a saved project and after a crash, and *Save this sound* writes it.

## Files

Only these may change, plus the dev log `docs/devlog/010-19.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/projects/{ProjectText,ProjectDocument}.kt`, `S/tracks/{ProjectWork,ProjectFiles,ProjectSession}.kt`: change
- `PT/projects/`, `PT/tracks/{ProjectWorkTest,ProjectWindowTest}.kt`: tests

## To do

1. Tests first.
2. One `section=` line for each later section, and version 7, only for a project that has one. Checked as an edit is: in order, inside the recording, 70 to 150%, 1,000 at most; 100% is allowed.
3. A change of a section is an unsaved change.
4. *Save this sound*: the tempos are in the sound; a section starts where it was heard, at 100%; every mark is where it was heard, within one frame.
5. Read docs/devlog/010-12.md first: a check that refuses what the app makes loses work without a word. Every state that the app can make reads back, `==`; test the longest and the slowest.
6. (From 010-17) `heardFrames` and `stretched` in `ProjectSession.kt` assume one tempo.
7. (Review of 010-17) `ProjectSession.kt:615` and `ProjectWork.kt:203` work out a length from `tempo` alone. *Save this sound* takes every place from the map of the whole track, never from `part(n)`.

## Done when

- [ ] A file with sections read again, `==`; one without keeps its version and text, `==`
- [ ] *Save this sound*: every start and mark within one frame
- [ ] The affected tests pass, without warnings; no test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The controls (010-20) and the screens (010-21).
