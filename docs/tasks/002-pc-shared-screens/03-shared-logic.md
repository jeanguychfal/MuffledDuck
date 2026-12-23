# Task 002-03: Shared Kotlin that draws nothing

- **Feature branch:** `feature/002-pc-shared-screens`
- **Task branch:** `task/002-pc-shared-screens-03`
- **ADR:** [0006](../../adr/0006-pc-app-build-and-shared-ui.md), sections "Folders", "What moves, what changes", "API of the shared code"
- **Design:** none
- **Needs:** 002-01, 002-02

## Goal

The controllers, models and recording logic live in `shared/` and are compiled by both builds.

## Files

Only these may change, plus the dev log `docs/devlog/002-03.md`. The short names (`A/`, `S/`, `F/`, `P/`, `PT/`, `AT/`) are explained at the
top of [ADR 0006, Tasks](../../adr/0006-pc-app-build-and-shared-ui.md#tasks).

- Move `A/` to `S/`: `AudioEngine`, `HeldNotes`, `NativeAudioEngine`, `Note`, `PianoLayout`; `audio/{AudioController,NativeTunerEngine,PitchHistory,SpectrumHistory,TunerEngine}`;
  `model/*`; `record/{CallMonitor,FilePlayer,PlaybackController,RecordController,RecorderEngine,Recording,RecordingNames,RecordingStore}`; `settings/Settings` (all `.kt`)
- Split `A/audio/FrameClocks.kt` into `A/audio/VsyncFrameClock.kt` and `S/audio/IntervalFrameClock.kt`
- Create `S/RecordWiring.kt`, `S/PianoStyle.kt`, `A/NativeLibrary.kt`, `P/NativeLibrary.kt`
- Move `AT/fakes/{FakeEngines,FakeRecording}.kt` to `F/fakes/`. Create `PT/SharedLogicTest.kt` (a take through the fakes, on the PC build)
- Change `A/MuffledDuckApplication.kt`, `A/PianoView.kt`, `android/app/build.gradle.kts`, `apps/pc/build.gradle.kts`, `scripts/ci/affected.py`

## To do

1. Move the files with `git mv`, same packages, no change of behavior.
2. Add the source folders to both builds. If `kotlin.srcDir` outside the project does not work with the Android plugin, stop and report.
3. Add `PianoStyle` with today's values; `PianoView` reads it.
4. Add `loadNativeLibrary` on each side (the PC one follows ADR 0007, section "Native library").
5. `affected.py`: `shared/` gives `android=true` and `pc=true`.

## Done when

- [ ] AC1: no line of `screenshots.sha256` changes
- [ ] AC2, AC3, AC4: existing tests pass, only imports change
- [ ] `shared/` holds no `android.*` and no `java.awt`
- [ ] `Android APK` and `pc-linux` pass on the pushed branch
- [ ] Reviewer approved, dev log written

## Out of scope

Screens (`ui/`).
