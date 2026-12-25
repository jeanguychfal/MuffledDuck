# Task 007-14: Part 2 complete in both apps

- **Feature branch:** `feature/007-autotune`
- **Task branch:** `task/007-autotune-14`
- **ADR:** [0014](../../adr/0014-autotune-in-the-app.md), Tests
- **Design:** [007](../../design/007-autotune.md), "Main path" (part 2)
- **Needs:** 007-13
- **In parallel with:** none

## Goal

Note by note correction is tested as a whole on the phone and the PC, and documented.

## Files

Only these may change, plus the dev log `docs/devlog/007-14.md`.

- Change `PT/pc/PcTracksTest.kt`, `AD/TracksTest.kt`, `docs/ARCHITECTURE.md`, `docs/TESTING_ON_PC.md`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## To do

Write the tests first. The ADR has the formulas, the signatures and the thresholds: follow them to the letter.

- The rows of the ADR's Tests that concern these files.

**From the review of 007-09:**

- `AD/TracksTest.kt`, back during a search: `compose.drawFrame()` before `pressBack`; look at the time of a full search on the
  emulator and leave a clear margin under the 60 s limit.
- `docs/TESTING_ON_PC.md`: "the screen stays on" cannot be seen in a search of a few seconds: use a long recording or drop it.
- `docs/ARCHITECTURE.md`: closing the PC window ends the process; it does not give the search up.

**From the review of 007-11:** a command on notes while the sound plays: check the position of the playback too (whole app, real
library). AC24 and AC29 with the real library: add the tenor sax and the guitar.

**From the reviews of 007-13.** `S/ui/Phrases.kt`, `S/ui/tracks/TracksScreen.kt`, `PT/ui/TracksScreenTest.kt` and the "New texts" of the
design may also change, for these points only:

- Remove `autotuneHint` ("Whole track. ▶ to hear, switch off to compare."), its branch and its text in the design: it can no longer
  appear
- The tests of a drag given up by a change of track, or by a selection removed: they must fail if the preview stays

## Done when

- [ ] Criteria: Prepares AC33.
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] A full manual run of CI on the task branch is green, emulator and Windows included
- [ ] Reviewer approved, dev log written

## Out of scope

Anything new.
