# Task 005-15: Remove the first round, whole-app tests and documentation

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-15`
- **ADR:** [0012](../../adr/0012-tracks-as-data.md), sections "What changes in earlier ADRs", Tests, Consequences
- **Design:** [005](../../design/005-mix.md), "Acceptance criteria"
- **Needs:** 005-14
- **In parallel with:** none

## Goal

Nothing of the two old controllers is left, the whole app is tested where task 14 did not, and the documentation is right.

## Files

Only these may change, plus the dev log `docs/devlog/005-15.md`.

- Delete `S/mix/`, `S/edit/{EditController,EditEngine,EditState,NativeEditEngine}.kt`, `F/fakes/{FakeEditing,FakeMixing}.kt`, `PT/mix/`, `PT/edit/{EditController,NativeEditing}Test.kt`,
  `bridge/include/muffledduck/bridge/EditHost.hpp`, `bridge/src/EditHost.cpp`, `bridge/jni/{EditJni,MixJni}.cpp`, `tests/bridge/EditHostTest.cpp`
- Create `S/edit/FrameRange.kt` (`FrameRange` and `EditKind`, from `EditEngine.kt`)
- Change `S/record/{RecordController,RecordingStore}.kt`, `S/RecordWiring.kt`, `S/ui/Phrases.kt`, `F/ui/TestApp.kt`, `A/MuffledDuckApplication.kt`, `P/pc/PcApp.kt`, the four `CMakeLists.txt` of `bridge`, `tests`,
  `apps/pc/native` and `android/app/src/main/cpp`
- Tests changed: `PT/pc/{Closing,PcTracks}Test.kt`, `AD/{Tracks,AndroidFilePlayer}Test.kt`, `AT/record/{RecordController,RecordingStore}Test.kt`, and the imports or KDoc of any other test that names a deleted class
- From the reviews: `S/ui/tracks/{TracksScreen,TrackDialogs}.kt`, `S/edit/ImportController.kt`, `AT/ui/TracksTest.kt`, `S/ui/record/RecordingDialogs.kt`, `scripts/android/emulator-screenshots.sh`
- Documentation: `docs/ARCHITECTURE.md`, `docs/TESTING_ON_PC.md`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. PC, real library: three tracks edited, moved and leveled, undone to the start, played, exported; preview and export identical (AC12, AC13, AC24).
2. A take, an import and an export in between change nothing (AC16). **Record** during an export gives both files (AC30).
3. The app closed, then killed, during an export (AC28, 003 AC32). An export that fails, then works.
4. PC: the file of a track deleted outside the app: the message, then **✕** (design, "With the rest of the app").
5. Emulator: Home and a rotation with tracks open; the sound exported and played.

## To do

1. The deletions. `git grep -E "EditController|MixController|EditHost|EditSession|newEdit|newMix"` finds only `edit::EditSession` in C++ and past documents.
2. The unused texts and `RecordingStore.newEdit`, `newMix`. The parameter `mixEngine` and `editEngine` of `createRecordController`.
3. `ARCHITECTURE.md`: "Editing" and "Mixing" become one section. `TESTING_ON_PC.md`: the checks by hand of the editor and of the mix become one list for each device, with AC20, 003 AC15, AC22 and AC25, and 8 tracks with mixed rates.
4. From the review of 005-13: `limited` of `S/ui/tracks/TrackDialogs.kt` and of `S/ui/record/RecordingDialogs.kt` become one.
5. From the same review: Robolectric never goes idle on a dialog with a text field (Rename, Export) wider than 320 dp. Find out whether a real phone
   draws without end too, which would drain the battery. On the emulator, set to a width of 360 dp or more, open each dialog and compare the count of
   `adb shell dumpsys gfxinfo com.muffledduck.app` a few seconds apart (in `scripts/android/emulator-screenshots.sh`, or a device test). If it
   does, fix both dialogs. If not, say so in the dev log, with the figures.
6. From the review of 005-14: a test that a cancelled touch on the navigator leaves the view (Android `TracksTest`); the text typed in the time and
   Export dialogs must not come back for another sound after Android has ended the app; the log line of the import that still says "or a sound is open".
7. A full manual run of CI on the task branch, green.

## Done when

- [ ] AC12, AC13, AC16, AC24, AC28, AC30, in the whole app
- [ ] Every AC of the design, and those of 003 and 004 that still hold, is named with its test, or "by hand", in the dev log
- [ ] No screenshot changes
- [ ] Reviewer approved, dev log written

## Out of scope

New behavior, project files (006).
