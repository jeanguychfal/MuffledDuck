# Task 006-11: Projects and autotune together

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-11`
- **ADR:** [0015](../../adr/0015-project-folders.md), and 0013 and 0014 of 007-autotune (on `main` once it is merged)
- **Design:** [006](../../design/006-projects.md)
- **Needs:** 006-10, and 007-autotune merged into `main`. If 006 is merged first, this task goes to 007
- **In parallel with:** none

## Goal

`main`, with autotune, is merged into the feature branch, and no work on autotune is lost in silence by a project.

## Files

`main` holds 007 since 07d3462 (2026-12-25). Merging it conflicts in: `MuffledDuckApplication`, `PcApp`, `PcLoop`, `RecordWiring`,
`RecordController`, `Program`, `TrackEngine`, `TrackHistory`, `TracksController`, `TracksState`, `AppShell`, `Phrases`, `RecordingList`,
`TracksScreen`, `TestApp`, the tests `PcLoopTest`, `ProgramTest`, `TracksStateTest`, `TracksScreenTest`, and `PRODUCT.md` with the
indexes of the ADRs, designs, dev logs and tasks. The autotune itself goes in `ProjectDocument`, `ProjectText`, `ProjectWork`,
`ProjectSession`, and their tests.

## To do

Agreed between the two Production Managers on 2026-12-24:

1. A track's autotune (on, key, strength, reference pitch, fixes) is in the project file, in the safety copy, and in what *changes not saved* compares. The version of the file is raised only if a track has one. The fixes have limits: the file is untrusted.
2. When a save points the tracks at their copies, the notes that were found follow, without a new search.
3. Opening a project, or **Continue**, with autotune on: the notes are searched before the track can be heard.
4. *Save this sound* writes the corrected sound, which then has no autotune. It is enabled for a track with autotune and no edit. **Undo** brings back the former sound with its notes.
5. A track whose sound is missing stays flat, keeps its autotune at the next save, and blocks no other track.
6. From 006-04: what Save writes of a track is listed twice in `ProjectWork` (`Written` and `saved`): the autotune goes in both. `Program.kt`, `TrackEngine.kt`, `TrackHistory.kt` and `ProgramTest.kt` conflict: keep both sides. `tuning` of `MixPart` is passed by name.
7. From 006-05 and 006-09: `pitchMaps` follows the map of files in `ProjectSession.saved`; `TopBar` and `SecondLine` conflict. In a project, the second line shows, in this order: messages, the selection, "changes not saved"; 007's hint of the notes view only when there is nothing to save, in place of the project's name.

## Done when

- [ ] A test for each point above, seen failing first
- [ ] Export before closing and after opening, with autotune: the same file, byte for byte
- [ ] All tests of both features pass, in a full CI run
- [ ] Reviewer approved, dev log written

After it: the check of the whole feature, then the pull request into `main`. The Product Owner said on 2026-12-25 to open it once this task is done, without being asked again. They merge it.

## Out of scope

New behavior of either feature.
