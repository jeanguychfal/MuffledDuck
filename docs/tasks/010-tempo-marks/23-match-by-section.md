# Task 010-23: Match by section

- **Feature branch:** `feature/010-tempo-marks-match-sections`
- **Task branch:** `task/010-tempo-marks-23`
- **ADR:** [0023](../../adr/0023-sections.md), "Match", "A tempo set by hand", task 9b.2
- **Design:** [010-tempo-marks](../../design/010-tempo-marks.md), "Sections", the table of **Match**, "The BPM"
- **Needs:** 010-21, 010-22
- **In parallel with:** 010-24

## Goal

**Match** works on a track with sections, and a track with sections can be the reference.

## Files

Only these may change, plus the dev log `docs/devlog/010-23.md`. `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/`, `FX/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`.

- `S/tracks/{MatchTool,TracksState,TrackTempo}.kt`, `S/ui/tracks/MatchRow.kt`: change
- `PT/tracks/`, `PT/ui/`: tests; `AT/` for a screen that changes

## To do

1. Tests first.
2. What 9a disabled on a track with sections is enabled: **Match**, the choice as reference. From another track: left alone if one section is set by hand, and named.
3. A section set by hand is kept, but the one at the cursor. A section heard twice: up to the first one heard again; the rest keeps its tempo.
4. The second line says the result of the section at the cursor. A track without sections: the same calls and results as before, `==`.
5. Remove `Phrases.matchNoBeatInReference` if nothing uses it.
6. (Second review of 010-20) `Track.part(n)` in `Sections.kt` is no longer used by the app: use it here, or remove it with its tests' use.

## Done when

- [ ] AC28 through the app, with the real engine
- [ ] One step of **Undo**, with `sectionsByHand`
- [ ] At most 2 new screen tests
- [ ] The affected tests pass, without warnings; no test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

**Even out** (010-24), where to split (slice 10).
