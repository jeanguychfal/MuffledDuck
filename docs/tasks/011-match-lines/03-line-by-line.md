# Task 011-03: Match all, line by line

- **Feature branch:** `feature/011-match-lines-hear`
- **Task branch:** `task/011-match-lines-03`
- **ADR:** [0024](../../adr/0024-match-lines.md), task 3
- **Design:** [011-match-lines](../../design/011-match-lines.md)
- **Needs:** 011-01, 011-02
- **In parallel with:** nothing

## Goal

One tap, and all the tracks of the window are heard together, beat on beat.

## Files

Only these may change, plus the dev log `docs/devlog/011-03.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{MatchTool,EvenTool,TrackTempo}.kt`, `S/tracks/LineMatch.kt` (new): change
- `PlacedSection.kept` is dead since 011-02: remove it where it stands, `BeatEngine`, `NativeBeatEngine`, `FakeBeats.kt`, `bridge/jni/BeatJni.cpp`, `beat/` and their tests
- `PT/tracks/`, `PT/ui/`, `AT/` for a screen that changes

## To do

1. Tests first.
2. `Track.bent`: the points of `Track.evening`, with the function of `EvenTool` that both use. Always from the recording, never on top of the last result.
3. The lines are drawn from `known`: they go through the marks.
4. A track that is together already is left as it is, `==`. A repeated part, or a count that is not sure: one speed. Sections: as in 010.
5. **As played** gives one speed back, at the BPM and place shown. **Even out** and it: the last one wins.

## Done when

- [ ] AC1, AC2, AC4 (without the words), AC6, AC8, AC9 through the app, with the real engine
- [ ] The project reads back, `==`; *Save this sound*, cuts and the export give what is heard
- [ ] At most 2 new screen tests
- [ ] The affected tests pass, without warnings; no test is weakened; a test goes only with the rule that it checks, and the dev log names it
- [ ] Reviewer approved, dev log written

## Out of scope

The words in the lanes; tracks with sections line by line.
