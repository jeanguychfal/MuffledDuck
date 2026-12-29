# Task 010-13: Even out on the screen

- **Feature branch:** `feature/010-tempo-marks-even-out`
- **Task branch:** `task/010-tempo-marks-13`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), section 5 ("In Kotlin"), task 7.4
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Even out", the sketches "Matched, but played unevenly" and "After Even out", **⋮**, texts of slice 7
- **Needs:** `SpeedMap` of 010-11, then all of it
- **In parallel with:** 010-12

## Goal

The user evens a track, sees it, and takes it back.

## Files

Only these may change, plus the dev log `docs/devlog/010-13.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/WaveformGeometry.kt`, `S/ui/tracks/{WaveShape,TrackWaveform,TrackLanes,BeatLines,TempoMenu,MatchRow,TracksScreen}.kt`, `S/ui/TempoPhrases.kt`: change
- `PT/tracks/WaveformGeometryTest.kt`, `PT/ui/`, `AT/java/com/muffledduck/app/ui/ScreenshotTest.kt`, `AT/screenshots.sha256`, one whole-app test of even out and open again: tests

## To do

1. Tests first.
2. Each column of the waveform asks `SpeedMap` for its frames, in the large view and in the lanes; marks and lines too.
3. **Even out**, "Even out · needs 3 marks" (disabled), **As played** in **⋮**; "even" in the lane; the texts of slice 7.
4. Look at each new screenshot before accepting its hash.

## Done when

- [ ] AC21 to AC25 on the screen
- [ ] At most 8 new screen tests, one whole-app test
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Splitting (slice 9).

## From the review of 010-12

- `EvenSaid.NoRoom(id)` (no place: `at` is on the other two only): **Even out** and **As played** changed nothing; show the text of `repeatNoRoom`, "No room: a track ends at 31 minutes at the latest."

## From the review of 010-11

- `shared/src/testFixtures/kotlin/com/muffledduck/app/fakes/FakeBeats.kt` may change: `FakeBeatEngine` must write the counts, or **Even out** does nothing in screen tests.
- `tempoText` (`ui/tracks/TracksScreen.kt`) and `isStill` (`ui/tracks/TrackWaveform.kt`) look only at `tempo`: check them for an evened track.
- A **Match** stopped by the limits of an evened track gives `MatchSaid.Done` without that track, and `evenSaid`, perhaps for another track than the current one: show `evenSaid`, never a calm "matched" in its place.
