# Task 003-06: Editor screen and the Edit entry

- **Feature branch:** `feature/003-waveform-editing`
- **Task branch:** `task/003-waveform-editing-06`
- **ADR:** [0009](../../adr/0009-editor-in-the-app.md), sections Microphone, API (`SystemBack`), Tests and Screenshot hashes
- **Design:** All of the [design](../../design/003-waveform-editing.md)
- **Needs:** 003-05

## Goal

**Edit** in the ⋮ menu opens the complete editor, in both layouts, on the phone and the PC.

## Files

Only these may change, plus the dev log `docs/devlog/003-06.md`.

- Create `S/ui/edit/EditorScreen.kt`, `A/ui/SystemBack.kt`, `P/ui/SystemBack.kt`, `AT/ui/EditorTest.kt`, `PT/ui/EditorScreenTest.kt`
- Change `S/ui/edit/{Waveform,Overview}.kt`, `PT/ui/WaveformTest.kt` (point 4 only), `S/ui/AppShell.kt`, `S/ui/record/{RecordTool,RecordingList}.kt`, `AT/ui/{ScreenshotTest,RecordingDialogsTest}.kt`, `android/app/src/test/screenshots.sha256`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. `EditorScreen` in portrait and landscape, shown by `RecordTool` while an editor is open.
2. **Edit** first in the menu, the question when leaving, `SystemBack`, the microphone off while the editor shows.
3. New screenshots, then the hashes by the procedure of the ADR: look at every new picture.
4. From the review of 003-05: a touch that the system takes away (cancelled, for example by the phone's back gesture) is not a release. It puts back
   the selection and the cursor of before the touch, as a second finger does, and is never a tap; the small waveform stays where it is. Test it, if
   possible with a synthesized cancel. Also add a test that fails without the guard on `numFrames` (a *Trim* in the middle of a drag), and
   rename `aTapOnTheWaveformAboveAGripIsNotTheGrip`, which drags.

## Done when

- [ ] AC1, AC2, AC5 to AC8, AC20, AC34 to AC37
- [ ] Only `record_menu_portrait` and `record_menu_landscape` changed among the 45 existing hashes
- [ ] The `Android APK` job passes on the final commit
- [ ] Reviewer approved, dev log written

## Out of scope

Whole-app tests with the real library.
