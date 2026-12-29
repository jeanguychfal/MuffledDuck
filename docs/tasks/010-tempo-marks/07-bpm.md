# Task 010-07: The tempo in BPM

- **Feature branch:** `feature/010-tempo-marks-bpm`
- **Task branch:** `task/010-tempo-marks-07`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), tasks 4.1 and 4.2
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "The BPM", the panel after slice 4, texts of slice 4
- **Needs:** 010-05
- **In parallel with:** 010-08

## Goal

The user sets the tempo of a track in beats a minute, also of a track alone, and goes back to the original tempo.

## Files

Only these may change, plus the dev log `docs/devlog/010-07.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{TempoTool,TracksController,TrackTempo}.kt`: change
- `S/ui/tracks/{TempoPanel,TrackDialogs,TracksScreen}.kt`, `S/ui/Phrases.kt`: change; `S/ui/tracks/TempoMenu.kt`: create
- `PT/tracks/`, `PT/ui/{TempoPanelTest,TracksScreenTest}.kt`, `AT/java/com/muffledduck/app/ui/ScreenshotTest.kt`, `AT/screenshots.sha256`, one whole-app test of the BPM: tests

## To do

1. Tests first.
2. A tempo set in BPM: the number shown is that of the lines heard. Limits: 70 and 150% of the recording, said in BPM. One use of − or +, held or not, is one step of **Undo**.
3. The panel of slice 4: the BPM in the place of the percentage, which goes small under it, to read only; **⋮** with **Original tempo** only.
4. The dialog takes "104" and "103,5".
5. No tempo known: "– BPM", disabled.
6. New texts in `Phrases.kt`, not in `TempoPhrases.kt`: 010-08 changes that one.
7. Look at each new screenshot before accepting its hash.
8. (Review of 010-05) A track with a found beat must show its BPM as soon as its lines appear: today `beatsPerMinute` reads `match.found`, which only a tap on **Match** fills.
9. (Review of 010-05) `Tempos.dragged` has no caller left: remove it with its tests, and correct the comment of `setTempo`, which still names the drag and the slider.

## Done when

- [ ] AC6, AC7, AC9, AC10
- [ ] At most 8 new screen tests, one whole-app test
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Even out, split and count in **⋮** (slices 7 to 9), warnings (010-08).
