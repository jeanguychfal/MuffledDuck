# Task 004-07: Pickers, whole app and documentation

- **Feature branch:** `feature/003-waveform-editing` (shared with 003, as the PO asked)
- **Task branch:** `task/004-edit-tab-import-07`
- **ADR:** [0010](../../adr/0010-edit-tab-import.md), sections "The phone's picker", "The PC's picker", Tests
- **Design:** [004](../../design/004-edit-tab-import.md)
- **Needs:** 004-05, 004-06

## Goal

The user chooses a file on the phone and on the PC, and the whole path is tested with the real library.

## Files

Only these may change, plus the dev log `docs/devlog/004-07.md`.

- Create `A/edit/UriSound.kt`, `P/pc/SoundFileDialog.kt` (with `FileSound`), `AT/edit/UriSoundTest.kt`, `AT/ui/SoundPickerTest.kt`, `PT/pc/SoundFileDialogTest.kt`,
  `AD/ImportTest.kt`, `PT/pc/PcImportTest.kt` (real library: import, edit, take in between, save, close during an import)
- Change `A/ui/MuffledDuckApp.kt`, `P/pc/PcWindow.kt`, `android/app/build.gradle.kts` (`tests/sounds` as test assets), `PT/pc/PcEditingTest.kt` (point 4), `PT/edit/NativeImportTest.kt` (point 5), `docs/ARCHITECTURE.md`, `docs/TESTING_ON_PC.md`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. The two pickers. A second tap while one is open does nothing.
2. Whole-app tests on the PC and on the emulator.
3. `ARCHITECTURE.md`; in `TESTING_ON_PC.md`, the checks by hand (AC23, AC24) and those of 003 that name the old place of the editor. Look also for "five tabs" in the README and the documents, and report what is wrong outside your files.
4. `PcEditingTest.aTakeOfTheTestToneIsEditedHeardAndSaved` failed on Windows in about half of the runs (51496362960, 51500186252, 51510550614 first attempt). Its `play()` waits for a clip other than the last one, but a clip
   is an address, which can be used again. Count the plays instead, and check that this explains the failure.
5. From the review of 004-05, in `NativeImportTest`: check that the imported copies of the MP3, the FLAC and a WAV of a tone are at 440 Hz within 1 cent; retry
   `recover()` after the killed process only on Windows.

## Done when

- [ ] AC10, AC14, AC19, AC21, AC24, AC25
- [ ] A full manual CI run passes on the final code, emulator included
- [ ] Reviewer approved, dev log written
