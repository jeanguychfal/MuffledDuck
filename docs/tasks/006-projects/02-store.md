# Task 006-02: The project store: save, recovery, list

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-02`
- **ADR:** [0015](../../adr/0015-project-folders.md), "Saving", "Undo and leftovers" (deleting), "A project that is not whole", API (`ProjectStore`)
- **Design:** [006](../../design/006-projects.md), "Save", "Rename, delete, share", "When something goes wrong"
- **Needs:** 006-01
- **In parallel with:** 03 and 04

## Goal

Save, open, list, rename, delete and clean up project folders. The last good save is never lost, and a file that the app did not make is never deleted.

## Files

Only these may change, plus the dev log `docs/devlog/006-02.md`.

- Create `S/projects/ProjectStore.kt`, `PT/projects/{ProjectStore,ProjectCrash}Test.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. `ProjectStoreTest` and `ProjectCrashTest` as in the ADR: stopped before and after **every** operation, then recovered; the same with the recovery stopped.
2. The user's own files (a `.wav`, a text, a folder) are unchanged after each action, a failed save included.
3. The sounds of a damaged project copied by a first save: the damaged folder stays the same, byte for byte.

## To do

1. As in the ADR. A step that the crash tests show to be unsafe goes back to the PM; do not change the order on your own.
2. From the review of 006-01: after writing the project file, read it back and compare it with the document, not only that it can be read. Log the number of ignored keys and sections.
3. Every file change goes through `Disk`, or the crash tests cannot see it. `Make.Write` writes outside it: its tests must also leave half a file and stop.
4. The order of syncs and renames is asserted from the list of operations of `FakeDisk`, as a power cut is not simulated.

## Done when

- [ ] AC4, AC8, AC15, AC16, AC22, AC23, AC25 to AC27, for the files
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

Controllers, screens, the safety copy's own file.
