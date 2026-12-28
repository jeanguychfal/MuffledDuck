# Task 009-05: Recording only records

- **Feature branch:** `feature/009-cleanup-record`, on top of `feature/009-cleanup-loops`
- **Task branch:** the same: the part has one task
- **ADR:** [0021](../../adr/0021-kotlin-packages-without-loops.md), PR 2
- **Design:** none, the user sees no change
- **Needs:** 009-04

## Goal

`RecordController` keeps the take, the playback and the list. `wiring/AppControllers.kt` creates the controllers and connects them.
No loop is left in the logic.

## Files

- `shared/`, `android/app/src/`, `apps/pc/src/`: what the ADR lists for PR 2, and the callers that it changes
- `PackagesTest.kt`: exactly the table of the ADR
- `docs/ARCHITECTURE.md`: the class trees

## To do

1. A commit that only moves: `git mv` of `RecordWiring.kt` to `wiring/AppControllers.kt`, `NoTrackEngine`.
2. The cut of `RecordController`, with the API of the ADR, then the callers, then the tests.

## Done when

- [ ] The criteria of PR 2 and "For PR 1 and PR 2" in the ADR. The PM starts the manual CI run
- [ ] Start, leaving the app, a take and closing do the same calls, on the same threads, in the same order: the dev log says how it was
      compared
- [ ] App code: about +20 lines net. More than +50: stop and report
- [ ] Tests: same names and assertions, in `RecordControllerTest` or `wiring/AppControllersTest`. A new test only for an order that none
      covers
- [ ] Reviewer approved, dev log written

## Out of scope

`TestWindow` creating the window alone (009-06), the screens loop, `TracksController`.
