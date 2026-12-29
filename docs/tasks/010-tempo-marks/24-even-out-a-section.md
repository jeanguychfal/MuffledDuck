# Task 010-24: Even out one section

- **Feature branch:** `feature/010-tempo-marks-match-sections`
- **Task branch:** `task/010-tempo-marks-24`
- **ADR:** [0023](../../adr/0023-sections.md), "Even out", task 9b.3
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Even out", AC21
- **Needs:** 010-21
- **In parallel with:** 010-23

## Goal

**Even out** and **As played** do the section at the cursor, and the sections after it stay in step.

## Files

Only these may change, plus the dev log `docs/devlog/010-24.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{EvenTool,TracksController}.kt`, `S/ui/tracks/TempoMenu.kt`: change
- `PT/tracks/`, `PT/ui/`: tests; `AT/` for a screen that changes

## To do

1. Tests first.
2. If another section follows, the first and last marks of the section stay in place and the beats between become equal; the BPM moves by about 1% at most (99% of tracks; not a limit in the code). The last or only section is as in 0022.
3. **As played** takes back this section alone. What 9a disabled is enabled.
4. `speedMap.tempos`, `beyond`, `evened` and `unevened` are of the whole track (review of 010-17): the limits of a section need its own.

## Done when

- [ ] AC21 to AC25 for one section of two
- [ ] The other sections: the same samples, `==`, and the same places, to the frame
- [ ] At most 2 new screen tests
- [ ] The affected tests pass, without warnings; no test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

**Match** (010-23).
