# Task 010-09: Drag a mark, and the spoken actions

- **Feature branch:** `feature/010-tempo-marks-move-marks`
- **Task branch:** `task/010-tempo-marks-09`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), task 6.1
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Marks: one button, one drag", "Without dragging, and spoken", texts of slice 6
- **Needs:** 010-07, 010-08
- **In parallel with:** 010-10

## Goal

The user moves a mark by dragging it, and can do everything without a drag.

## Files

Only these may change, plus the dev log `docs/devlog/010-09.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{MarkTool,TracksController}.kt`, `S/ui/tracks/{TrackWaveform,TracksScreen,BeatLines}.kt`, `S/ui/TempoPhrases.kt`: change; `S/ui/tracks/MarkDrag.kt`: create
- `PT/tracks/MarkToolTest.kt`, `PT/ui/`, `AT/java/com/muffledduck/app/ui/ScreenshotTest.kt`, `AT/screenshots.sha256`: tests

## To do

1. Tests first.
2. `moveMark(frame, to)`: one step of **Undo** for a drag, no sample changed. A mark in a repeated part moves in every copy. It cannot pass another mark, and the rule of 0.15 s holds.
3. Within 16 dp of a mark, at any height, the finger holds the mark, with a dotted line across all tracks. Elsewhere one finger scrolls, as today. A drag that is cut off (call, app in background) puts the mark back.
4. **Next mark**, **Mark before**, **Move the mark earlier**, **Move the mark later** (0.01 s), and "*n* marks".

## Done when

- [ ] AC12 whole, AC19 (its last sentence is checked by the PO)
- [ ] At most 8 new screen tests
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Moving the start of a section (slice 9).
