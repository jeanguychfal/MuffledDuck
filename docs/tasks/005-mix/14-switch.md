# Task 005-14: The app shows the new window

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-14`
- **ADR:** [0012](../../adr/0012-tracks-as-data.md), sections "The import while tracks are open", "What changes in earlier ADRs", Tests
- **Design:** [005](../../design/005-mix.md), "Main path", "Opening one sound while tracks are open", "With the rest of the app"
- **Needs:** 005-10, 005-13
- **In parallel with:** none

## Goal

The Edit tab is the list or the window, with the real engine in both apps. The old screens and their tests go; the old controllers stay, unused, until task 15.

## Files

Only these may change, plus the dev log `docs/devlog/005-14.md`.

- Change `S/record/RecordController.kt`, `S/ui/AppShell.kt`, `S/ui/edit/{EditTool,EditHome}.kt`, `S/ui/record/RecordingList.kt`, `S/ui/Phrases.kt`, `S/ui/tracks/*.kt` (fixes only), `A/MuffledDuckApplication.kt`,
  `P/pc/{PcApp,PcLoop}.kt`
- Tests changed: `PT/ui/{EditTab,SixTabs,Screens}Test.kt`, `PT/edit/{ImportController,NativeImport}Test.kt`, `PT/tracks/TracksAndTakesTest.kt`, `PT/mix/MixControllerTest.kt` (its case of `canEdit`), `PT/pc/{PcImport,PcLoop,PcWindow}Test.kt`, `AT/ui/{EditTab,RecordingDialogs,RecordTool,Tracks,Screenshot}Test.kt`,
  `AT/record/RecordControllerTest.kt`, `AT/edit/UriSoundTest.kt`, `android/app/src/test/screenshots.sha256`, `AD/ImportTest.kt`
- Create `PT/pc/PcTracksTest.kt`, `AD/TracksTest.kt`
- Delete `S/ui/edit/{EditorScreen,Overview,Waveform}.kt`, `S/ui/mix/`, `PT/ui/{EditorScreen,Waveform,MixLanes,MixScreen}Test.kt`, `AT/ui/{Editor,Mix}Test.kt`, `PT/pc/{PcEditing,PcMix}Test.kt`,
  `AD/{Editing,Mix}Test.kt`, `PT/edit/EditorAndTakesTest.kt`, `PT/mix/MixAndTakesTest.kt` (they open the editor through `RecordController.edit`, which changes here)

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. One tap on a row, and one on **⋮ > Edit**, opens the window (AC2); the three rows of the table when tracks are open.
2. An import from the first screen opens; from the picker it is ticked; during another tab it goes on (AC22, AC23).
3. The menu: "Open in the Edit tab" for a track and for one that **Undo** can bring back (AC29); **Edit** disabled during an export and an import.
4. The screen, and the PC, are kept on from **▶** on, during the preparation too.
5. The cases of `EditorAndTakesTest` on `edit` and `canEdit`, in `TracksAndTakesTest`.
6. `PcTracksTest` and `AD/TracksTest`: the scenarios of the four whole-app tests they replace, one by one, in the new window. On the emulator use `deviceComposeRule()` ([dev log 004-08](../../devlog/004-08.md)).

## To do

1. `RecordController`: `edit`, `canEdit` and the end of an import use `tracks`; the import is blocked by a take only. `editor` and `mixer` stay as fields that nothing in the app uses.
2. `EditTool`: `TracksScreen` if there are tracks or one is opening, else `EditHome`, with **Browse…** instead of *Import a sound* and *Mix sounds*, and "*name* cannot be opened." in red.
3. `AppShell`, `PcLoop`, `RecordingList`; `NativeTrackEngine` in both apps.
4. The screenshots: `editor_*`, `mix_*` and `record_menu_used_*` go; `edit_*` are made again. **The `tracks_*` pictures of task 13 must not change.**
5. A manual run of CI with everything, on the task branch: the device tests are compiled only there.

From the reviews of 005-11 and 005-13:

- `AppShell` pauses `tracks` when the tab is left, as it does the editor and the mix today. The end of an import calls `tracks.imported`.
- The flags of the Export and time dialogs are reset only if `TracksScreen` is drawn once without tracks. When Android has killed the app with a dialog
  open, opening a recording must not bring the dialog back: reset them where the Edit tab has no tracks, or make them not outlive the process.

## Done when

- [ ] AC1: the 47 other screenshots are identical
- [ ] AC2, AC15, AC16, AC22, AC23, AC29, AC30, AC31 ("nothing open"), in the app; 003 AC8; 004, all that still holds
- [ ] The dev log says where each deleted test case went
- [ ] The full run of CI is green, emulator and Windows included
- [ ] Reviewer approved, dev log written

## Out of scope

Deleting the old controllers and native code, documentation.
