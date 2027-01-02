# Task 010-12: Even out in the project

- **Feature branch:** `feature/010-tempo-marks-even-out`
- **Task branch:** `task/010-tempo-marks-12`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), section 4 and "The file", task 7.3
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Even out"
- **Needs:** `SpeedMap` of 010-11
- **In parallel with:** 010-13

## Goal

An evened track is found again in a saved project, and *Save this sound* writes it.

## Files

Only these may change, plus the dev log `docs/devlog/010-12.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/projects/{ProjectText,ProjectDocument}.kt`, `S/tracks/{ProjectWork,ProjectFiles,ProjectSession}.kt`: change
- `PT/projects/`, `PT/tracks/{ProjectWorkTest,ProjectWindowTest}.kt`: tests

## To do

1. Tests first.
2. `even=` and version 6, written only for a project that has an evened track. Checked as an edit is.
3. The length check of `ProjectText`, and the three places of `ProjectSession` that assume one tempo, ask `SpeedMap`.
4. *Save this sound* writes the evened sound, empties `evening`, and moves the marks to where they are heard.

5. (Review of 010-11) `evened` also carries the shift of the start: it can be under 0 or past the end of the recording. Read a minus sign, check only the frames (inside, in order) and the speeds between two points, and keep both values as they are, or **As played** is no longer exact after opening. Test: a first mark near 0:00 whose line is before it.
6. (Review of 010-11) `S/tracks/EvenTool.kt`, `even()`, may change for this: after two **Even out** at another tempo than 100%, **As played** ends 1 tick off in 17 of 60 sets. Move the start by heard(new whole shift) minus heard(old whole shift), not by heard(the last step). Test it over many sets, with `==`.

7. (Review of 010-12) `projects` cannot ask `SpeedMap` (ADR 0021), so the length of an evened track is not checked on reading, and **Even out** refuses a track that would end after 31 minutes (`EvenSaid.NoRoom`; `S/tracks/{EvenTool,TracksState}.kt`).

## Done when

- [ ] AC23 after opening again; a project without evening keeps today's version and the same text, `==`
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Sections (version 7).
