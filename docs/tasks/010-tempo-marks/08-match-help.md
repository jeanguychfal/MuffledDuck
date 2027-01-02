# Task 010-08: One mark, and what Match says

- **Feature branch:** `feature/010-tempo-marks-match-help`
- **Task branch:** `task/010-tempo-marks-08`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), task 5.1 and "Match with marks"
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "What Match does", texts of slice 5
- **Needs:** 010-05
- **In parallel with:** 010-07

## Goal

**Match** works with a single mark, warns of a large change, and says what to mark, also in the reference.

## Files

Only these may change, plus the dev log `docs/devlog/010-08.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/MatchTool.kt`, `S/ui/tracks/MatchRow.kt`, `S/ui/TempoPhrases.kt`: change
- `PT/tracks/MatchToolTest.kt`, or a file of its own beside it; `PT/ui/MatchRowTest.kt`; `AT/java/com/muffledduck/app/ui/ScreenshotTest.kt`, `AT/screenshots.sha256`: tests

## To do

1. Tests first.
2. One mark and no found beat: only the start moves, so that the mark is on the nearest line drawn in the reference. One mark on a found beat: that mark is on a line, at the found tempo.
3. The reference chosen in advance: the first other track with a clear beat or two marks.
4. A result under 90% or over 110% is said in place of the calm text, for the current track or for another one.
5. The other texts of slice 5.
6. At most two new screenshots: 010-07 changes `screenshots.sha256` too, and both are merged later.

## Done when

- [ ] AC15 with one mark, AC17
- [ ] 89 and 111% are told, 91 and 109% are not
- [ ] At most 4 new screen tests, in a file of their own
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

"Split near" (slice 10), "Try ⋮ Even out" (slice 7).
