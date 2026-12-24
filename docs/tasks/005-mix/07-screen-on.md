# Task 005-07: Screen on while a mix is prepared

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-07`
- **ADR:** [0011](../../adr/0011-mix.md), "Screens" (its sentence about `KeepScreenOn` and `PcLoop` is wrong: see below)
- **Design:** [005](../../design/005-mix.md), "Listening": the screen stays on while it plays
- **Needs:** 005-06

## Goal

Found by the last review. `KeepScreenOn` and `PcLoop` follow `playback.playing`, which is false while the mix is written before it is heard. For long
sounds the phone can then lock itself, which pauses the mix: it never starts. They must also follow `mixer.state.playing`.

## Files

Only these may change, plus the dev log `docs/devlog/005-07.md`.

- Change `shared/src/main/kotlin/com/muffledduck/app/ui/AppShell.kt`, `apps/pc/src/main/kotlin/com/muffledduck/app/pc/PcLoop.kt`
- Tests: `apps/pc/src/test/kotlin/com/muffledduck/app/ui/MixScreenTest.kt`, `apps/pc/src/test/kotlin/com/muffledduck/app/pc/PcLoopTest.kt`

## To do

1. The tests first, seen failing: on from **▶**, still on during the preparation and the playback, off after a pause and at the end.
2. The condition in both places.

## Done when

- [ ] The screen or the computer is kept on from **▶** until the mix is paused or ends
- [ ] No existing test or screenshot changes
- [ ] Reviewer approved, dev log written

## Out of scope

A pause asked by the system during the preparation (backlog).
