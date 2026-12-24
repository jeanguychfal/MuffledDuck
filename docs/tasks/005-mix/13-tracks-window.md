# Task 005-13: The window, the picker and the dialogs

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-13`
- **ADR:** [0012](../../adr/0012-tracks-as-data.md), section "Screens"
- **Design:** [005](../../design/005-mix.md), "Screens", "Choosing sounds", "Export", "States"
- **Needs:** 005-11, 005-12
- **In parallel with:** none

## Goal

`TracksScreen`, complete in both layouts, with its panel, the picker, Export and the questions. Tests show it through a tool of their own; the app still shows the first round.

## Files

Only these may change, plus the dev log `docs/devlog/005-13.md`.

- Create `S/ui/tracks/{TracksScreen,TrackPanel,TrackPicker,TrackDialogs}.kt`, `PT/ui/{TracksScreen,TrackPicker}Test.kt`, `AT/ui/TracksTest.kt`
- Change `S/ui/edit/EditHome.kt` (only: the import's progress and its message become `internal`), `S/ui/Phrases.kt`, `AT/ui/ScreenshotTest.kt`, `android/app/src/test/screenshots.sha256`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

Take the cases of `EditorScreenTest`, `MixScreenTest` (PC), `EditorTest` and `MixTest` (phone) one by one, but those about the first screen, the menu and the tabs, which are for task 14. Among the new ones:

1. The heights of AC6, at 360 x 640 with 1 and 8 tracks and at 640 x 360 with 8. Every control reached at 1000 x 640, 360 x 480 and with large text (AC7).
2. The panel with and without a selection has the same height. The switch is absent with one track.
3. A typed time in its three forms, and an unreadable one (AC10). A held **+** is one step (AC14).
4. The picker: ticks, *n*, the ninth disabled, an import with its progress and **Cancel**, back, nothing lost by a rotation.
5. Export: the proposed name follows the choice until the user types; a used or forbidden name; **Exporting…**; the message with the dB (AC27).
6. The two questions, also after a rotation (AC15). The second line shows the first state that applies.

## To do

1. `TracksScreen` and `TrackPanel`. The bar, **▶** and the large view never scroll. With large text the bar may take two lines.
2. `TrackPicker`, with `RecordingChoice` or a row like it, and `LocalPickSound` for **Browse…**.
3. `TrackDialogs`: Export with the rules and messages of *Rename*; the typed time; the two questions.
4. The screenshots of AC31, but "nothing open", as `tracks_*`, through `AppShell(tools = ...)` with a tool "edit" that shows the window. Look at each one.
5. If a sketch of the design does not fit, take the closest that does and say so in the dev log.

From 005-11, settled by the PM: `closePicker` works at any time, a take included, so that **Cancel** and the back key are never dead. This task may change
`S/tracks/TracksController.kt` and its test for that.

The name field of **Export** stops at `RecordingNames.MAX_LENGTH`, as *Rename* does: `export` does not check it.

From the review of 005-11: when the old sound reaches its end during the 300 ms before a restart, `onEnded` (`S/tracks/TrackPlayer.kt`) cancels the
restart, and the playback stops though the new sound is longer. Fix it, with its test first in `TracksControllerTest`.

## Done when

- [ ] AC6, AC7, AC10, AC14, AC15, AC18, AC21, AC22, AC27, AC31, AC32, for the window; 003 AC7, AC11
- [ ] No existing hash changes: only `tracks_*` lines are added
- [ ] Reviewer approved, dev log written

## Out of scope

The first screen, the Record tab, the switch.
