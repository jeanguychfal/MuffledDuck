# Task 008-03: Project file, version 3

- **Feature branch:** `feature/008-sound-tools`
- **Task branch:** `task/008-sound-tools-03`
- **ADR:** [0016](../../adr/0016-sound-tools.md)
- **Design:** [008-sound-tools](../../design/008-sound-tools.md)
- **Needs:** 008-02
- **In parallel with:** 04, 05. Its test with the real library waits for 04

## Goal

Project file, version 3. In: `shared`: `projects`.

## Files

Only these may change, plus the dev log `docs/devlog/008-03.md`. Short names as in [ADR 0012](../../adr/0012-tracks-as-data.md#tasks); `C/` = `tests/`.

`S/projects/ProjectText.kt`, `PT/projects/{ProjectTextTest,NativeProjectsTest}.kt`

## To do

Write the tests first: those that the ADR lists for this part, and the criteria below. The ADR has the API, the rules and the thresholds.

Read `docs/devlog/006-11.md` first: what something new in a track must do to be kept in a project.

A file of version 2 or older still opens. The limits against hostile files are in 0016. If the test with the real library cannot pass before 04 is merged, say it in the dev log and leave that test to 04; do not weaken it.

From the review of 008-02:

- `edit=repeat 0 100`, without copies, is read today as a Repeat with none. It must be Damaged, with a test.
- The loop of `ProjectTextTest` over the kinds writes a Repeat without copies: give it copies.
- `ProjectText` keeps its own `MAX_EDITS`: use the one of `Track.kt`.

## Done when

- [ ] Criteria covered: AC11 (file)
- [ ] The affected tests pass, without warnings; no existing test is removed or weakened
- [ ] Reviewer approved, dev log written

## Out of scope

The other tasks of [0016](../../adr/0016-sound-tools.md#tasks).
