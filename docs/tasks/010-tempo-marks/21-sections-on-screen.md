# Task 010-21: Sections on the screen

- **Feature branch:** `feature/010-tempo-marks-sections`
- **Task branch:** `task/010-tempo-marks-21`
- **ADR:** [0023](../../adr/0023-sections.md), task 9a.5
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Sections", the sketches with sections, **⋮**, texts of slice 9
- **Needs:** 010-20, 010-19 for the whole-app test
- **In parallel with:** none

## Goal

The user sees the sections, splits, joins and sets the BPM of each.

## Files

Only these may change, plus the dev log `docs/devlog/010-21.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/ui/tracks/{TrackWaveform,TrackLanes,BeatLines,WaveShape,MarkDrag,TempoMenu,TempoPanel,TracksScreen}.kt`, `S/ui/TempoPhrases.kt`: change
- `PT/ui/`, `AT/java/com/muffledduck/app/ui/ScreenshotTest.kt`, `AT/screenshots.sha256`, one whole-app test (split, two BPM, open again): tests

## To do

1. Tests first.
2. The flag of each start, "sax, section 2/3" above the large view, "sax · 3 sections" in the lane, lines and marks of each section.
3. **Split here** and **Join with section *n*** in **⋮**, and what is spoken.
4. What is disabled until 9b says nothing new: no text for it.
5. Look at each new screenshot before accepting its hash.
6. (Review of 010-14) `TrackLanes.kt` asks for the lines of a counted track several times at each drawing, also during a drag: 9 ms a call with 1,000 lines and 200 cuts on a PC. Keep the result while the track is the same (`remember`).
7. (From 010-17) `WaveShape.kt` remembers a drawing by `tempo` and `evening`: add `sections`, or the drawing goes stale. The same in the other files of the screen.
8. (Second review of 010-17) Lines and marks of a section are placed with `ticksAt(first + x)` of the whole track, not with `part(n).ticks(x)`: this one is up to 35 ms off on an evened track, and AC2 allows 30. Test it on an evened track.
9. (Review of 010-20) `withHeld` in `MarkDrag.kt` moves only marks: during the drag of a start, the flag, the lines and the sound drawn after it must follow. A start without a mark (after *Save this sound*) has a flag, and can be joined but not dragged. Read "for 010-21" in docs/devlog/010-20.md.
10. (Second review of 010-20) While playing, − and + stay enabled as long as one is held, and the BPM shown is that of the held section.

## Done when

- [ ] AC26, AC27, AC29 and AC31 on the screen
- [ ] At most 8 new screen tests, one whole-app test
- [ ] The affected tests pass, without warnings; no test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

**Match** and **Even out** by section (9b), where to split (slice 10).
