# Task 006-01: Project file format, names and disk

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-01`
- **ADR:** [0015](../../adr/0015-project-folders.md), "Folders and names", "The project file", API (`ProjectDocument` to `Disk`, `SaveRequest` to `SaveOutcome`)
- **Design:** [006](../../design/006-projects.md), "Rename, delete, share" (names)
- **Needs:** none
- **In parallel with:** none

## Goal

What tasks 02 to 04 compile against: the plain data of a project, its text format, the rules on names, and the disk operations with a fake that can stop or fail at each one. Nothing uses them yet.

## Files

Only these may change, plus the dev log `docs/devlog/006-01.md`.

- Create `S/projects/{ProjectDocument,ProjectText,FileNames,Disk,SaveRequest}.kt`, `F/fakes/FakeDisk.kt`, `PT/projects/{ProjectText,FileNames,Disk}Test.kt`
- Change `S/record/RecordingNames.kt`, `S/ui/record/RecordingDialogs.kt`, `S/ui/tracks/TrackDialogs.kt` (`NameProblem.Reserved` only), `S/ui/Phrases.kt` (its text), and the existing tests of these if a `when` needs the new case

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. Every row of `ProjectTextTest` in the ADR: the example written and read back equal, each limit at its edge and one past it, cut after each byte, 10 000 random changes with a fixed seed.
2. `FileNames`: reserved names in any case and before a dot, names free ignoring case, 60 characters, names that try to leave the folder.
3. `SystemDisk` on real files: `copy` and `rename` refuse an existing target, `replace` takes its place, a source that cannot be read is told apart from a full disk. `FakeDisk` stops before or after any operation, fails once, and lists the operations.

## To do

1. Signatures exactly as in the ADR. A type that `SaveRequest` needs and that a later task owns goes in the file that the ADR names for it.
2. Recording names keep their rules of today: a reserved name is refused for projects only, unless the ADR says otherwise.

## Done when

- [ ] AC6 for the names, AC25 for reading
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

Saving, recovery, the list, any controller or screen.
