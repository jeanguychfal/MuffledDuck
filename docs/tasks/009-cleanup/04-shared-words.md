# Task 009-04: Shared data in `model`, and the test that refuses a loop

- **Feature branch:** `feature/009-cleanup-loops`
- **Task branch:** the same: the part has one task
- **ADR:** [0021](../../adr/0021-kotlin-packages-without-loops.md), PR 1
- **Design:** none, the user sees no change
- **Needs:** 009-01, 009-02

## Goal

The plain data that several features share is in `model`, so that `projects` needs neither `tracks` nor `edit`. `PackagesTest`
refuses any dependency that is not on its list.

## Files

- `shared/`, `android/app/src/{test,androidTest}`, `apps/pc/`: the moves of the ADR for PR 1, and the imports that they change
- `apps/pc/src/test/kotlin/com/muffledduck/app/PackagesTest.kt`: create
- `docs/ARCHITECTURE.md`: only what names a moved file

## To do

1. A commit that only moves whole files, with their package and import lines.
2. The files that are cut in two (`Track.kt`, `Autotune.kt`), then `PackagesTest`, each in its commit.

## Done when

- [ ] Every line "PR 1" of "What moves", and nothing else, is done
- [ ] The criteria of PR 1 and "For PR 1 and PR 2" in the ADR. The PM starts the manual CI run
- [ ] App code: about +62 lines net, imports only. More than +90: stop and report
- [ ] Tests: same names and assertions as before, and `PackagesTest`, which is shown to refuse a forbidden import
- [ ] Reviewer approved, dev log written

## Out of scope

`RecordController` and `RecordWiring.kt` but for their imports (009-05), the screens loop, `TracksController`.
