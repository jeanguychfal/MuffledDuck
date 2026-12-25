# Task 006-10: Both apps, whole-app tests and documentation

- **Feature branch:** `feature/006-projects`
- **Task branch:** `task/006-projects-10`
- **ADR:** [0015](../../adr/0015-project-folders.md), "Folders and names", "The safety copy" (Android, PC), Tests
- **Design:** [006](../../design/006-projects.md), all the criteria
- **Needs:** 006-08, 006-09
- **In parallel with:** none

## Goal

Both apps give their folders, so projects work for real. The whole is tested, measured and documented.

## Files

Only these may change, plus the dev log `docs/devlog/006-10.md`.

- Change `A/MuffledDuckApplication.kt`, `P/pc/{PcApp,PcLoop,Closing,PcTexts}.kt`, `S/ui/{AppShell,AppPlatform}.kt`, `PT/pc/*`, `AD/*`, `AT/ui/*`, `screenshots.sha256`, `docs/{ARCHITECTURE,TESTING_ON_PC}.md`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. `PcProjectsTest` on Windows, `ProjectsTest` on the emulator, as in the ADR: the process killed after a change, then **Continue**.
2. An existing installation: its recordings are untouched and the list of projects starts empty.
3. Screenshots of AC29; those of AC1 do not change.

## To do

1. As in the ADR. Write in the dev log one line per criterion AC1 to AC31: the test that covers it, or *by hand*.
2. The checks by hand for the phone and the PC, most important first; the time of the first save read in the emulator's log.
3. In the checks by hand for the PC: a recordings folder that is in OneDrive. Replace a sound, close the window, and look that the former file is gone (from the review of 006-02: Java may not see such a folder as an ordinary one).
4. "For the next tasks", 10, of [006-03](../../devlog/006-03.md), [006-05](../../devlog/006-05.md) and [006-09](../../devlog/006-09.md): `flush` in the background, `awaitSafetyCopy` in `Closing`, the screen kept on while `saving`.
5. In the checks by hand: TalkBack in the first screen and the window; the largest text size.

## Done when

- [ ] AC1, AC3, AC9, AC12, AC27, AC29, AC31, and every other criterion checked once in the whole app
- [ ] All existing tests pass
- [ ] Reviewer approved, dev log written

## Out of scope

New behavior.
