# Task 005-12: The time line: large view, list of tracks, navigator

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-12`
- **ADR:** [0012](../../adr/0012-tracks-as-data.md), section "Screens"
- **Design:** [005](../../design/005-mix.md), "One time line", "Placing a track", "Spoken labels", "New texts"
- **Needs:** 005-09
- **In parallel with:** 10 or 11

## Goal

The three drawings that share one zoom, one scroll and one cursor, driven by a `TracksState`, and all the new texts. Not shown by the app yet.

## Files

Only these may change, plus the dev log `docs/devlog/005-12.md`.

- Create `S/ui/tracks/{WaveShape,TrackWaveform,TrackLanes,Navigator}.kt`, `PT/ui/{TrackWaveform,TrackLanes,Navigator}Test.kt`
- Change `S/edit/WaveformGeometry.kt`, `PT/edit/WaveformGeometryTest.kt`, `S/ui/Phrases.kt`, and the imports of `S/ui/edit/{Waveform,Overview}.kt`, `S/ui/mix/MixLanes.kt`, `PT/ui/{Waveform,MixLanes}Test.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

Take the cases of `WaveformTest` and `MixLanesTest` one by one: each has its equal here, on the time line. Among the new ones:

1. `columns` for a view that starts before the sound or ends after it: 0 outside, and the same values inside.
2. At three zooms and scrolls, a click of each track is at the same *x* in its lane and in the large view, within 1 dp; the cursor too (AC3).
3. A drag in a lane moves and selects nothing; a drag in the large view selects and moves nothing; up and down scrolls the list (AC4).
4. A drag from the silence into the sound selects only the sound; one entirely in the silence selects nothing; a tap in the silence moves the cursor.
5. Sticking to the cursor. During a drag, the columns are not computed again, also when zoomed in and moved by a whole screen.
6. Navigator: a bar for each track, the current one distinct, a tap and a drag (AC5). The spoken labels (AC32).

## To do

1. Move `WaveShape`, `takenAway` and `slop` to `ui/tracks/WaveShape.kt`.
2. The three drawings. Their parameters are the state, `cursor`, and one function for each command: no controller inside.
3. All the texts of the design's "New texts", those of task 13 included. Texts no longer used are removed by task 15.
4. Print the pictures in the log of the PC tests, as `MixLanesTest` does, and look at them.

## Done when

- [ ] AC3 to AC5, AC9 (drag), AC32 (labels); 003 AC9 to AC14, AC36
- [ ] No screenshot of the phone changes
- [ ] Reviewer approved, dev log written

## Out of scope

Bar, panel, picker, dialogs, the switch.
