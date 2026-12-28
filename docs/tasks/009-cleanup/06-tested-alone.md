# Task 009-06: The window and the import tested alone

- **Feature branch:** `feature/009-cleanup-window`, on top of `feature/009-cleanup-record`
- **Task branch:** the same: the part has one task
- **ADR:** [0021](../../adr/0021-kotlin-packages-without-loops.md), PR 3
- **Design:** none, no app code changes
- **Needs:** 009-05

## Goal

The tests of the tracks window create a `TracksController`, not the app. Those of the import create an `ImportController`.
What one feature does to another is tested in few places, with the whole app.

## Files

- `shared/src/testFixtures/`, `apps/pc/src/test/`: what the ADR lists for PR 3

## To do

1. The window: `TestWindow` creates it alone; `TestAppWindow` extends it with the whole app.
2. The import, in a commit of its own: only if it needs at most 40 new lines. If not, leave it and say why.

## Done when

- [ ] The criteria of PR 3 in the ADR
- [ ] Tests: the same methods and assertions. Those that move class are listed in the dev log
- [ ] A test that moved to the window alone still fails if its behavior breaks: 3 trials at least, noted in the dev log
- [ ] Reviewer approved, dev log written

## Out of scope

Any file under `src/main`, the screen tests, the tests of the phone.
