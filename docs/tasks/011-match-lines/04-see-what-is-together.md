# Task 011-04: See which tracks are together

- **Feature branch:** `feature/011-match-lines-see`
- **Task branch:** `task/011-match-lines-04`
- **ADR:** [0024](../../adr/0024-match-lines.md), tasks 4 and 5 in one, "One leader, and the lanes"
- **Design:** [011-match-lines](../../design/011-match-lines.md), "What happens to each track", "Texts"
- **Needs:** 011-03
- **In parallel with:** nothing

## Goal

The user sees before the tap what will move and onto what, and after it which tracks are together, which are not, and what each one needs.

## Files

Only these may change, plus the dev log `docs/devlog/011-04.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/LaneStates.kt` (new), `S/tracks/{MatchTool,EvenTool,TracksState}.kt`: change
- `S/ui/tracks/{TrackLanes,MatchRow,TempoPanel,TempoMenu}.kt`, `S/ui/{TempoPhrases,Phrases}.kt`: change
- `PT/tracks/`, `PT/ui/`, `AT/`, `FX/`; `android/app/src/androidTest/` only where a text changed

## To do

1. Tests first.
2. First commit, pushed: `LaneState` and its values, worked out in `MatchTool.shown` with `apartFrom`, kept until the track, its beats or the leader change. The drawing asks the engine nothing.
3. The lane of each track, with the Tempo tool: leads · apart · ✓ together · mark two beats · mark near *0:24* · a part repeats. Without color alone, and spoken with the name.
4. The second line: "Match all: *2* tracks go onto *guitar*." before, "*2* of *3* together with *guitar*." or "All together with *guitar*." after. More urgent texts of 010 first. "± 4%" under the BPM.
5. Delete the texts that the design removes ("even" in the lane, "*n* tracks matched.") and `MatchSaid.Done.apart`, with their tests.
6. A track with sections, or with a repeated part, tells the truth: together only if it is.

## Done when

- [ ] AC4, AC5 and AC10 of the design; the words of AC1 and AC2
- [ ] An opened project shows its states once the beats are found; **Undo** brings them back
- [ ] Both rows and the texts fit at 360 dp with names of 6 letters; at most 6 new screen tests
- [ ] The affected tests pass, without warnings; no test is weakened; a test goes only with the rule that it checks, and the dev log names it
- [ ] Reviewer approved, dev log written

## Out of scope

The tap on "mark near" (part 3); sections line by line (part 2).
