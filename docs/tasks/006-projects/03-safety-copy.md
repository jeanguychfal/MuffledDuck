# Task 006-03: The safety copy

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-03`
- **ADR:** [0013](../../adr/0013-project-folders.md), "The safety copy", API (`SafetyCopy`)
- **Design:** [006](../../design/006-projects.md), "The safety copy"
- **Needs:** 006-01
- **In parallel with:** 02 and 04

## Goal

Write what is not saved within 2 seconds, on a thread that never waits for the audio work, and read it at the next start.

## Files

Only these may change, plus the dev log `docs/devlog/006-03.md`.

- Create `S/projects/SafetyCopy.kt`, `PT/projects/SafetyCopyTest.kt`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. `SafetyCopyTest` as in the ADR, in virtual time: 1 s after the first of many changes with the latest state, `flush`, `awaitWritten`, `changed(null)` during a writing leaves no file, with `audio-control` blocked.
2. Stopped at each operation of the disk: the former copy or the new one is read, never a part. A truncated one is ignored and deleted.
3. A disk that fails: a log line, and the next change tries again.

## To do

1. As in the ADR.

## Done when

- [ ] AC12, AC13, for the file
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

Deciding when there is something to lose (05), offering it (06, 08).
