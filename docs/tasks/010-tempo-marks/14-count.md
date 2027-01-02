# Task 010-14: Count double, Count half

- **Feature branch:** `feature/010-tempo-marks-count`
- **Task branch:** `task/010-tempo-marks-14`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), task 8.1 and "The file"
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "The BPM" (Twice or half what you feel?), texts of slice 8
- **Needs:** slice 7
- **In parallel with:** none

## Goal

The user says that the app counts half or twice the beats that they feel. No sample changes.

## Files

Only these may change, plus the dev log `docs/devlog/010-14.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{TrackTempo,Track,TempoTool,TracksController,ProjectWork,ProjectFiles}.kt`, `S/projects/{ProjectText,ProjectDocument}.kt`, `S/ui/tracks/{TempoMenu,TracksScreen}.kt`, `S/ui/{TempoPhrases,Phrases}.kt`: change
- `PT/tracks/`, `PT/projects/`, `PT/ui/`, `AT/java/com/muffledduck/app/ui/ScreenshotTest.kt`, `AT/screenshots.sha256`: tests

## To do

1. Tests first.
2. `count=-3…3`, an extra key without a new version. Until the user chooses, a track is counted as near as possible to the reference, as today.
3. The two lines of **⋮** show the number that they would give: "Count double · 208 BPM". One step of **Undo**.
4. *Save this sound* keeps the count. (Review of 010-06) A repeat off the beat can double the BPM after it: **Count half** must bring it back.

## Done when

- [ ] AC8
- [ ] Lines and number change, the program does not, `==`
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Bars.
