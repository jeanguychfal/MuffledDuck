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
- Change `S/ui/tracks/TrackWaveform.kt` (two fingers, wheel, times, cursor become `internal`; the gesture loop and `Spoken` are shared as ADR 0014 says), `S/ui/Phrases.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- Count a drag from where it is recognized ([005-12](../../devlog/005-12.md))
- Tests, switch off: bars dimmed, a vertical drag on a bar never calls `onMove`, a tap and a sideways drag do what they do on the waveform

**From the review of 007-10:** `NoteBars.of` takes up to 51 ms for 2000 notes with 2000 fixes on a computer. Keep the bars
(`remember`, with the track and the map as keys); never compute them at each redraw or step of a drag.

**From the first review and the designer (6909dec), before the merge.** `S/tracks/NoteBars.kt` and `PT/tracks/NoteBarsTest.kt` may
also change, for `reach` only:

- No compiler warning (`TrackNotes.kt`, `touchable` already implies a track)
- The cursor has a layer of its own (`graphicsLayer`): it does not redraw the notes
- A drag is given up if the track, or a selection not made by the drag itself, changes before the release; its preview goes at once
- Design: the spoken name "Notes, 0:38 long"; a note dragged past the last row stays drawn on it; over a full bar, the line of
  the pitch played has the color of the dot
- A bar narrower than the dot still shows its kind
- Tests: the view removed, and the track changed, during a drag; a note cut in two dragged; a drag back to where it started
- ADR 0014 (8a4cc17): one gesture loop, in `TrackWaveform.kt`, given a `FingerDrag`; `NoteBars.reach` gives the limits of a move,
  once for each drag. The existing tests of the waveform pass unmodified

## Done when

- [ ] Criteria: AC23, AC25, AC26, AC31.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

Showing it in the window.
