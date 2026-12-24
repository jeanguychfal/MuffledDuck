# Task 003-05: The two waveforms

- **Feature branch:** `feature/003-waveform-editing`
- **Task branch:** `task/003-waveform-editing-05`
- **ADR:** [0009](../../adr/0009-editor-in-the-app.md), sections Drawing, Gestures and Tests
- **Design:** Waveform, Touch and mouse, Selection, Spoken labels of the [design](../../design/003-waveform-editing.md)
- **Needs:** 003-03

## Goal

The large and the small waveform: drawing, gestures with fingers and mouse, spoken labels and screen reader actions.

## Files

Only these may change, plus the dev log `docs/devlog/003-05.md`.

- Create `S/ui/edit/{Waveform,Overview}.kt`, `PT/ui/WaveformTest.kt`
- Change `S/ui/Phrases.kt` (all the new texts, also those of task 6)

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. `Waveform` and `Overview`, taking an `EditState` and callbacks, with no controller inside.
2. All the new texts of the design in `Phrases.kt`, also those of task 06.

## Done when

- [ ] AC11 to AC14 by touch and mouse, and AC36 for the waveforms, in `WaveformTest`
- [ ] The columns are computed again only when the peaks, the view or the size change; the cursor alone does not
- [ ] Pictures of both waveforms, seen by the developer and the reviewer
- [ ] Reviewer approved, dev log written

## Out of scope

The rest of the screen.
