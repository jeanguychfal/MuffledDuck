# Task 005-11: The controller of the window, and its playback

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-11`
- **ADR:** [0012](../../adr/0012-tracks-as-data.md), sections "What happens", "Nothing stays open", "The import while tracks are open", API (`TracksController`, `TrackPlayer`)
- **Design:** [005](../../design/005-mix.md), "Tracks" to "With the rest of the app"
- **Needs:** 005-09
- **In parallel with:** 10 or 12

## Goal

`TracksController` does everything the window will ask, with a fake engine. `RecordController` creates it beside the editor and the mixer, which the app still uses.

## Files

Only these may change, plus the dev log `docs/devlog/005-11.md`.

- Create `S/tracks/{TracksController,TrackPlayer}.kt`, `PT/tracks/{TracksController,TrackPlayer,TracksAndTakes}Test.kt`
- Change `S/record/RecordController.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

One test at least for each row of "What happens". Take the cases of `EditControllerTest`, `EditorAndTakesTest`, `MixControllerTest` and `MixAndTakesTest` one by one: each has its equal here, or a line in the
dev log says why not. Those on `RecordController.edit` and `canEdit` are for task 14. Among the new ones:

1. A mixed series on three tracks, undone to the first track as opened; a removed track comes back with its edits; an undo whose file is gone (AC13).
2. One step for a held button, and for three tracks added at once (AC14). One of three cannot be read (AC21).
3. The table of "Opening one sound while tracks are open", each answer, with and without an export (AC15).
4. Cursor and range with and without a selection, at both ends, and where it goes at the end (AC17). **This track only** (AC18).
5. While playing: five steps 200 ms apart give one restart from the same time; a change that is not heard gives none (AC19).
6. `imported` with the picker open, with nothing open, and with neither; `closePicker` during an import (AC22, AC23).
7. An export is never given up, fails, is tried again; a take during it (AC28, AC30). `used` with a removed track (AC29). No name in any log line (AC33).

## To do

1. `TrackPlayer` first, alone, with its own tests: the preview, the 300 ms, following the player, a playback of the list that is never closed by it, the recording itself for an untouched track.
2. `TracksController`. Rules go in the classes of task 09, not here.
3. `RecordController`: `tracks`, blocked by a take, paused by `setForeground(false)`; `changeFile` refuses its files too; `start()` still deletes `preview.wav`. `edit`, `canEdit` and the import **do not change yet**.

From the review of 005-09: `newExport` does not clean the name it is given. Clean it and refuse forbidden characters before calling it ("x.wav", "a/b").

## Done when

- [ ] AC2, AC8 to AC19, AC21 to AC23, AC27 to AC30, AC33, for the logic; 003 AC6, AC8, AC21, AC25, AC33 and 004 AC8 to AC13, for the tracks
- [ ] All existing tests pass unchanged: the app still shows the first round
- [ ] Reviewer approved, dev log written

## Out of scope

Screens, the switch, the pause asked by the system during the silence (backlog).
