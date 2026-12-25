# Task 006-04: Tracks that can move to the project's copies

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-04`
- **ADR:** [0015](../../adr/0015-project-folders.md), "Undo and leftovers", "Changes not saved, and waiting" (the comparison), API ("Changes in `tracks`": `Track` to `ProjectWork`)
- **Design:** [006](../../design/006-projects.md), "Save", "Save this sound"
- **Needs:** 006-01
- **In parallel with:** 02 and 03

## Goal

The pure rules of the window's project: what is unsaved, what to save, and pointing the tracks and every step of Undo at the copies without reading anything again.

## Files

Only these may change, plus the dev log `docs/devlog/006-04.md`.

- Create `S/tracks/ProjectWork.kt`, `PT/tracks/ProjectWorkTest.kt`
- Change `S/tracks/{Track,TrackHistory,TrackEngine,Program,TrackPlayer}.kt`, `PT/tracks/{TrackHistory,Program,TrackPlayer}Test.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. `ProjectWork`: *unsaved* after each kind of change and after Undo back to the save; one recording used three times is copied once; a removed track's sound stays in the project once saved; the request and the map after a save, after a Replace and after a copy.
2. `TrackHistory.moved`: Undo to the first step across two saves and a Replace.
3. `TrackPlayer.moved`: **▶** after a save calls neither `read` nor `write` if the preview was ready.

## To do

1. As in the ADR. Everything here is on the main thread, without a file.

## Done when

- [ ] AC5, AC7, AC18, AC19, for the rules
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

The controller, screens, writing files.
