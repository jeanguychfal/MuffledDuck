# Task 010-11: Even out, and where each frame is heard

- **Feature branch:** `feature/010-tempo-marks-even-out`
- **Task branch:** `task/010-tempo-marks-11`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), section 5 ("In Kotlin"), the API (`evening`, `SpeedMap`), "Even out", task 7.2
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Even out"
- **Needs:** 010-07, 010-09, 010-10
- **In parallel with:** none, then 010-12

## Goal

**Even out** and **As played** work without a screen, and one class knows where a frame of a track is heard.

## Files

Only these may change, plus the dev log `docs/devlog/010-11.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{Track,Placing,Program,TrackPlayer,SpliceSearch,TracksState,TracksController,TrackTempo,MarkTool}.kt`: change; `S/tracks/{SpeedMap,EvenTool}.kt`: create
- `FX/fakes/FakeTracks.kt`: change
- `PT/tracks/`: tests

## To do

1. Tests first.
2. `SpeedMap` first, as its own commit pushed early: 010-12 and 010-13 start from it. It is the one place that knows where a frame of the edited sound is heard, both ways, and gives the nodes for the engine, with a node only where the speed changes ([0023](../../adr/0023-sections.md) needs it) (`MixPart.nodes`: a flat list, sound then heard).
3. `evening` in the track, kept for stretches of the recording, so that later cuts and copies change no speed. Every place of the ADR's list that assumes one tempo asks `SpeedMap`.
4. **Even out**, **As played**: one step of **Undo** each. The start moves so that the first line stays, to 0:00 at the least. A part outside 70 to 150% changes nothing and is named; one more than 10% from the rest is told.
5. Marks changed afterwards change no sample; the state says so, for "Marks changed. Even out again?".
6. (Review of 010-10) Never give the engine a pair of a few frames: one frame off in it counts as the steepest speed and shortens every fade of the sound from 30 to about 11 ms. Join such a pair with its neighbor.

### From the review of pull request 120 (decided by the PM)

7. **Never clamp one part alone.** The limits of the tempo of an evened track (`Placing.tempo`, `bpmLimits`) are those that keep every part within 70 to 150%. A **Match** outside them leaves the track unchanged and names the part, as `EvenSaid.OutOfRange` does. `S/tracks/MatchTool.kt` may change for this. Test the time between the beats as heard, not only "mark on its line": lines and marks go through the same map.
8. The lines of an evened track: the length of the sound is the evened one, and lines go from evened time to frames (`unevened`) before the pieces. Found beats given to `marked` are in evened time too. Tests: a last mark near the end, a repeated part.
9. **As played** gives back exactly the start, `==`, for a track away from 0:00: test many sets of marks, not one. At 0:00 the first line stays instead, as the design says.
10. Missing tests: a BPM after **Even out**, `canSaveSound` and `Placing.tempo` on an evened track.

## Done when

- [ ] AC21 to AC25, without the screens and the file; `ticks` to `frames` and back through `SpeedMap`, `==`
- [ ] **As played** gives the program of before, `==`
- [ ] **Match** after **Even out**: every mark within 0.02 s of its line
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The project file (010-12), the drawing and the menu (010-13).
