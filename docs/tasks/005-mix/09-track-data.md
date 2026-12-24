# Task 005-09: Tracks, time and history: data and rules in Kotlin

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-09`
- **ADR:** [0012](../../adr/0012-tracks-as-data.md), sections "Time", "Sound" (the table), API (Kotlin: `TimeLine` to `TracksState`, `RecordingStore`, `RecordingNames`), Tests
- **Design:** [005](../../design/005-mix.md), "Placing a track", "Undo", "Export"
- **Needs:** none
- **In parallel with:** 08

## Goal

The types that tasks 10 to 13 start from, and the pure rules on them. Nothing runs yet, nothing is drawn.

## Files

Only these may change, plus the dev log `docs/devlog/005-09.md`.

- Create `S/tracks/{TimeLine,Track,Placing,TrackHistory,TrackEngine,Program,TracksState}.kt`, `F/fakes/FakeTracks.kt`, `PT/tracks/{TimeLine,Placing,TrackHistory,Program,TracksState}Test.kt`
- Change `S/record/{RecordingStore,RecordingNames}.kt`, `AT/record/{RecordingStore,RecordingNames}Test.kt`, `PT/edit/EditedNameTest.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. `TimeLine`: for each usual rate from 8 to 192 kHz, frames to ticks and back is exact up to 31 minutes, without overflow; 1 ms and 0.01 s are exact; `text` rounds (0:59.996 is 1:00.00);
   `parsed`: "12.5", "1:02.35", "1:02,35", "90", and spaces around; refused: empty, "1:75", "-1", "1:2:3", letters.
2. `Placing`: what `MixTimeTest` checks, in ticks; sticking to the cursor; the nearest of two points; *Trim*, *Cut* at 0, *Cut* in the middle and fades on the start (AC11): in frames of the mix, exactly what
   was removed at one rate, within 1 frame when converted; 8 tracks end to end without a gap at one rate, and at most 1 frame when converted; `whole` with one and several tracks.
3. `TrackHistory`: a mixed series on three tracks comes back one by one; `goesOn` joins the same track only; `files` has the removed ones.
4. `Program`: each row of the table of the ADR; muted and alone; a muted track that is moved gives an equal program.
5. `TracksState`: `canTrim`, `canCut`, `canFade`, `canPlay`, `canExport`, `canAdd` for each flag.
6. `newExport`; `forExport`: "Mix", "Mix (2)", "x edited", ignoring case, 60 characters.

## To do

1. The files exactly as in the ADR: other tasks compile against them. `MixPart`, `MixStep` and `MixWriting` exist for a time in two packages, `mix` and `tracks`.
2. `FakeTrackEngine`, from `FakeEditEngine` and `FakeMixEngine`: lengths of the edits, files that cannot be read, steps, failures, the programs asked for. It holds no state for a file.
3. `newEdit` and `newMix` stay until task 15.

## Done when

- [ ] AC9 to AC11, AC13, AC14, AC17, AC18, AC27, for the rules
- [ ] The PC tests that draw nothing pass; no existing test changes, apart from additions
- [ ] Reviewer approved, dev log written

## Out of scope

The controller, native code, screens.
