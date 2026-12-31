# Task 011-02: One leader, and all the tracks follow

- **Feature branch:** `feature/011-match-lines-hear`
- **Task branch:** `task/011-match-lines-02`
- **ADR:** [0024](../../adr/0024-match-lines.md), task 2
- **Design:** [011-match-lines](../../design/011-match-lines.md)
- **Needs:** nothing
- **In parallel with:** 011-01

## Goal

**Match all** matches every track of the window to one leader, whichever track is current, those set by hand and those of an opened project too. Still at one speed.

## Files

Only these may change, plus the dev log `docs/devlog/011-02.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{MatchTool,TracksState,TracksController,TrackHistory,ProjectSession,SectionTool,MarkTool,TrackTempo}.kt`, `S/ui/tracks/MatchRow.kt`, `S/ui/{Phrases,TempoPhrases}.kt`: change
- `PT/tracks/`, `PT/ui/`, `AT/` for a screen that changes

## To do

1. Tests first.
2. The leader is the track that the user chose, else the first with a clear beat or two marks; it does not depend on the current track, and the first **Match all** fixes it. It never moves.
3. Delete `byHand` and `sectionsByHand` with their texts and tests. An older project opens as before.
4. The button says "Match all". The current track may be the leader: the tap works too.
5. The BPM of the leader can be changed; then **Match all** brings the others.

## Done when

- [ ] AC3 at one speed; AC2, second sentence: nothing of the leader changes, whichever track is current
- [ ] One step of **Undo** for all; a second tap changes nothing
- [ ] At most 1 new screen test
- [ ] The affected tests pass, without warnings; no test is weakened; a test goes only with the rule that it checks, and the dev log names it
- [ ] Reviewer approved, dev log written

## Out of scope

Line by line (011-03); the words in the lanes (the next pull request).
