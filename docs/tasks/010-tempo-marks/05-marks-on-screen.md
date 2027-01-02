# Task 010-05: The button, the marks and the next place on the screen

- **Feature branch:** `feature/010-tempo-marks-marks`
- **Task branch:** `task/010-tempo-marks-05`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), task 2.3
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), the sketches, "Marks", "How the app fills in the lines", the panel after slice 2, texts of slice 2
- **Needs:** 010-04
- **In parallel with:** 010-06

## Goal

The user marks beats by hand, sees the lines and the BPM, and matches a solo.

## Files

Only these may change, plus the dev log `docs/devlog/010-05.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/ui/tracks/{TempoPanel,TrackWaveform,BeatLines,TrackLanes,TracksScreen,MatchRow}.kt`, `S/ui/Phrases.kt`: change; `S/ui/TempoPhrases.kt`: create; `S/ui/tracks/TempoDrag.kt`: delete
- `PT/ui/`, `AT/java/com/muffledduck/app/ui/ScreenshotTest.kt`, `AT/screenshots.sha256`, one whole-app test of mark and match: tests

## To do

1. Tests first.
2. The panel of slice 2: **Mark a beat** or **Remove mark**, **Match**, **Done**; then −, the percentage, +, the reference. The slider and the drag that stretched go, with their code, texts and tests.
3. The mark is made when the finger goes down on the button, not at its release. It also works with the spoken actions and the keyboard.
4. One finger scrolls the time. A tap on a mark puts the cursor on it; a tap within 8 dp of a line puts the cursor on that line.
5. Marks three times as thick as lines, with a round handle; in the lanes too.
6. The next place: in the second line, and as a pale band two beats wide. The other texts of slice 2.
7. Look at each new screenshot before accepting its hash.
8. (Review of 010-04) `markAt` allows 5 ms and `tap` does not go to a mark: near a mark, put the cursor on the mark's own ticks (`heardMarks()`), or **Remove mark** never shows.
9. A lane with large text shows "no clear beat" before the other extra texts, as the tempo is already in the panel.

## Done when

- [ ] AC11 to AC16 (AC12 without the drag)
- [ ] At most 8 new screen tests, one whole-app test
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The BPM control (slice 4), warnings (slice 5), dragging a mark (slice 6).
