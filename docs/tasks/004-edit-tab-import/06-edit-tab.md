# Task 004-06: Edit tab

- **Feature branch:** `feature/003-waveform-editing` (shared with 003, as the PO asked)
- **Task branch:** `task/004-edit-tab-import-06`
- **ADR:** [0010](../../adr/0010-edit-tab-import.md), sections "Edit in the menu of the Record tab", "Six tabs", "Screenshots", Tests
- **Design:** [004](../../design/004-edit-tab-import.md)
- **Needs:** 004-02, 004-04

## Goal

The sixth tab: its first screen, the editor in it, **Edit** in the menu that leads there, and all the texts.

## Files

Only these may change, plus the dev log `docs/devlog/004-06.md`.

- Create `S/ui/edit/{EditTool,EditHome}.kt`, `AT/ui/EditTabTest.kt`, `PT/ui/EditTabTest.kt`
- Change `S/ui/{AppShell,ToolRegistry,ToolIcons,Phrases}.kt`, `S/ui/record/{RecordTool,RecordingList}.kt`, `S/ui/edit/{EditorScreen,Waveform,Overview}.kt`, `S/edit/EditController.kt` (`isOpen`),
  `AT/ui/{AppShellTest,EditorTest,RecordToolTest,RecordingDialogsTest,ScreenshotTest}.kt`, `PT/ui/{ScreensTest,EditorScreenTest,SixTabsTest}.kt`,
  `PT/pc/PcWindowTest.kt`, `PT/edit/{EditControllerTest,EditorAndTakesTest}.kt`, `AD/EditingTest.kt`, `android/app/src/test/screenshots.sha256`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. The Edit tool and its first screen, in both layouts and all the states of the design.
2. **⋮ > Edit** goes to the tab. The microphone does not run between the tap and the editor, with a test that fails without it.
3. The editor during a take. `isOpen` is removed, and so is the line of 004-03 in `RecordTool.edit()` that closes the playback.
   Zoom, the gestures and the small waveform are disabled too (`touchable` in `Waveform.kt` ignores `blocked` today).
4. Screenshots: look at every new picture. Compare the 61 that change with the script of the ADR, and put its output in the dev log.
5. From the review of 004-02: AC2 and AC3 on the phone, with its fonts and the six real tools. In `SixTabsTest`, a case where `heightDp` is more than the
   real height of the window (360 for 336). `openTool("record")` is not used: keep it so.

## Done when

- [ ] AC1 to AC8, AC11, AC18, AC20, AC26 to AC32
- [ ] The `Android APK` job passes on the final commit
- [ ] Reviewer approved, dev log written

## Out of scope

The pickers: **Import a sound** calls `LocalPickSound`.
