# Task 010-01: The beats of every track as soon as Tempo opens

- **Feature branch:** `feature/010-tempo-marks-lines`
- **Task branch:** `task/010-tempo-marks-01`
- **ADR:** [0022](../../adr/0022-marks-and-a-varying-tempo.md), section 1 and task 1.1
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Lines as soon as Tempo opens"
- **Needs:** none
- **In parallel with:** 010-03

## Goal

Opening **Tempo** finds the beats of each track, one after the other, also while something plays. No tempo, place or step of Undo changes. The lines are drawn from this data; what the screen says is task 010-02.

## Files

Only these may change, plus the dev log `docs/devlog/010-01.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/BeatSearch.kt`, `S/tracks/MatchTool.kt`, `S/tracks/TracksController.kt`: change
- `PT/tracks/{BeatSearchTest,MatchToolTest,TracksControllerTest}.kt`, `FX/fakes/FakeBeats.kt` (only if needed): tests

## To do

1. Tests first.
2. `BeatSearch.foundOf` as in the ADR: the beats of a sound with its edits, null while not known.
3. The search goes on while something plays or is prepared. A take, a save, an export and an opening still stop it.
4. The current track and the reference first. The state shows the lines of each track when its own search ends, and tells apart "still searching" from "no clear beat", for 010-02.
5. Undo, a cut, a copy or a move: the lines are worked out again from the rises already known. One track alone has lines too.
6. **Match** gives the same results as before.

## Done when

- [ ] AC1 to AC4, for the data
- [ ] The search under a playback, and stopped by a take, is tested
- [ ] The affected tests pass, without warnings; a test of behavior that the ADR replaces is changed, no other is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Texts and drawing (010-02), marks (slice 2).
