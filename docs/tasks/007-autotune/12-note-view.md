# Task 007-12: Large view with notes

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-12`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), "Part 2: the bars", Screens
- **Design:** [007](../../design/007-autotune.md), "Notes (part 2)", "Spoken labels"
- **Needs:** 007-10
- **In parallel with:** 11

## Goal

The view that draws the notes and turns gestures into choices and moves, not yet in the window, and every text of part 2.

## Files

Only these may change, plus the dev log `docs/devlog/007-12.md`.

- Create `S/ui/tracks/TrackNotes.kt`, `PT/ui/TrackNotesTest.kt`
- Change `S/ui/tracks/TrackWaveform.kt` (only: two fingers, wheel, times, cursor become `internal`), `S/ui/Phrases.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Count a drag from where it is recognized ([005-12](../../devlog/005-12.md))
- Tests, switch off: bars dimmed, a vertical drag on a bar never calls `onMove`, a tap and a sideways drag do what they do on the waveform

**From the review of 007-10:** `NoteBars.of` takes up to 51 ms for 2000 notes with 2000 fixes on a computer. Keep the bars
(`remember`, with the track and the map as keys); never compute them at each redraw or step of a drag.

## Done when

- [ ] Criteria: AC23, AC25, AC26, AC31.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Showing it in the window.
