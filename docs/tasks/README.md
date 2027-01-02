# Task board

Kept by the Production Manager. Status: `Waiting` · `Todo` · `Ready` · `In progress` · `In review` · `Merged` ·
`Blocked` · `Paused` (usage limit). Task files start from [TEMPLATE.md](TEMPLATE.md).

| Task | Feature | Title | Needs | Status | Branch or PR |
|---|---|---|---|---|---|
| [001-01](001-record-audio/01-wav-appender.md) | 001-record-audio | Growing WAV file and WAV duration | none | Merged | [PR 8](https://github.com/jeanguychfal/MuffledDuck/pull/8) |
| [001-02](001-record-audio/02-take-recorder.md) | 001-record-audio | Take recorder fed by the microphone stream | 001-01 | Merged | [PR 10](https://github.com/jeanguychfal/MuffledDuck/pull/10) |
| [001-03](001-record-audio/03-kotlin-api-and-store.md) | 001-record-audio | Recording interfaces, names and file store | none | Merged | [PR 9](https://github.com/jeanguychfal/MuffledDuck/pull/9) |
| [001-04](001-record-audio/04-jni-and-android-adapters.md) | 001-record-audio | JNI for takes, and the Android classes | 001-02, 001-03 | Merged | [PR 12](https://github.com/jeanguychfal/MuffledDuck/pull/12) |
| [001-05](001-record-audio/05-microphone-hold-and-playback.md) | 001-record-audio | Microphone hold and playback rules | 001-03 | Merged | [PR 14](https://github.com/jeanguychfal/MuffledDuck/pull/14) |
| [001-06](001-record-audio/06-record-controller.md) | 001-record-audio | The take, the meter, the list and the notice | 001-05 | Merged | [PR 15](https://github.com/jeanguychfal/MuffledDuck/pull/15) |
| [001-07](001-record-audio/07-wiring-strip-and-notices.md) | 001-record-audio | Wiring, recording strip, notices and screen on | 001-04, 001-06 | Merged | [PR 16](https://github.com/jeanguychfal/MuffledDuck/pull/16) |
| [001-08](001-record-audio/08-record-tab.md) | 001-record-audio | Record tab | 001-07 | Merged | [PR 17](https://github.com/jeanguychfal/MuffledDuck/pull/17) |
| [001-09](001-record-audio/09-row-menu-and-device-tests.md) | 001-record-audio | Row menu, dialogs and whole-app device test | 001-08 | Merged | [PR 18](https://github.com/jeanguychfal/MuffledDuck/pull/18) |
| [001-10](001-record-audio/10-analysis-stop-hang.md) | 001-record-audio | Fix the analysis thread that can hang on stop (existing bug, found by 001-02) | none | Merged | [PR 11](https://github.com/jeanguychfal/MuffledDuck/pull/11) |
| [001-11](001-record-audio/11-windows-shared-file.md) | 001-record-audio | Let a growing WAV file be read on Windows (found by 001-04) | none | Merged | [PR 13](https://github.com/jeanguychfal/MuffledDuck/pull/13) |
| [001-12](001-record-audio/12-silent-leave-and-error-log.md) | 001-record-audio | No notice after leaving the app, and a log line for every handled error | 001-09 | Merged | [PR 19](https://github.com/jeanguychfal/MuffledDuck/pull/19) |
| [002-01](002-pc-shared-screens/01-spike.md) | 002-pc-shared-screens | Size and drawing check on Windows | none | Merged | [PR 21](https://github.com/jeanguychfal/MuffledDuck/pull/21) |
| [002-02](002-pc-shared-screens/02-phone-baseline.md) | 002-pc-shared-screens | Phone baseline before anything moves | none | Merged | [PR 22](https://github.com/jeanguychfal/MuffledDuck/pull/22) |
| [002-03](002-pc-shared-screens/03-shared-logic.md) | 002-pc-shared-screens | Shared Kotlin that draws nothing | 002-01, 002-02 | Merged | [PR 23](https://github.com/jeanguychfal/MuffledDuck/pull/23) |
| [002-04](002-pc-shared-screens/04-shared-screens.md) | 002-pc-shared-screens | Shared screens | 002-03 | Merged | [PR 26](https://github.com/jeanguychfal/MuffledDuck/pull/26) |
| [002-05](002-pc-shared-screens/05-bridge.md) | 002-pc-shared-screens | Portable native bridge, tone and clip | 002-03 | Merged | [PR 24](https://github.com/jeanguychfal/MuffledDuck/pull/24) |
| [002-06](002-pc-shared-screens/06-pc-native-library.md) | 002-pc-shared-screens | PC native library | 002-05 | Merged | [PR 25](https://github.com/jeanguychfal/MuffledDuck/pull/25) |
| [002-07](002-pc-shared-screens/07-pc-window.md) | 002-pc-shared-screens | PC window with Tuner, Spectrum, Piano and Settings | 002-04, 002-06 | Merged | [PR 27](https://github.com/jeanguychfal/MuffledDuck/pull/27) |
| [002-08](002-pc-shared-screens/08-pc-recordings.md) | 002-pc-shared-screens | PC recordings | 002-07 | Merged | [PR 28](https://github.com/jeanguychfal/MuffledDuck/pull/28) |
| [002-09](002-pc-shared-screens/09-delivery.md) | 002-pc-shared-screens | Smoke tests, release and documentation | 002-08 | Merged | [PR 29](https://github.com/jeanguychfal/MuffledDuck/pull/29) |
| [002-10](../devlog/002-10.md) | 002-pc-shared-screens | Fixes from the first CI runs, by the Production Manager (no task file) | 002-09 | Merged | [PR 30](https://github.com/jeanguychfal/MuffledDuck/pull/30) |
| [003-01](003-waveform-editing/01-blocks.md) | 003-waveform-editing | Read and write WAV files in blocks | none | Merged | [PR 32](https://github.com/jeanguychfal/MuffledDuck/pull/32) |
| [003-02](003-waveform-editing/02-edit-library.md) | 003-waveform-editing | The edit library | 003-01 | Merged | [PR 34](https://github.com/jeanguychfal/MuffledDuck/pull/34) |
| [003-03](003-waveform-editing/03-editor-logic.md) | 003-waveform-editing | Editor logic in Kotlin, nothing drawn | none | Merged | [PR 33](https://github.com/jeanguychfal/MuffledDuck/pull/33) |
| [003-04](003-waveform-editing/04-bridge.md) | 003-waveform-editing | Bridge and JNI: both apps get the real engine | 003-02, 003-03 | Merged | [PR 35](https://github.com/jeanguychfal/MuffledDuck/pull/35) |
| [003-05](003-waveform-editing/05-waveform.md) | 003-waveform-editing | The two waveforms | 003-03 | Merged | [PR 36](https://github.com/jeanguychfal/MuffledDuck/pull/36) |
| [003-06](003-waveform-editing/06-editor-screen.md) | 003-waveform-editing | Editor screen and the Edit entry | 003-05 | Merged | [PR 37](https://github.com/jeanguychfal/MuffledDuck/pull/37) |
| [003-07](003-waveform-editing/07-whole-app.md) | 003-waveform-editing | Whole app and documentation | 003-04, 003-06 | Merged | [PR 38](https://github.com/jeanguychfal/MuffledDuck/pull/38) |
| [004-01](004-edit-tab-import/01-native-import.md) | 004-edit-tab-import | Native import | none | Merged | [PR 41](https://github.com/jeanguychfal/MuffledDuck/pull/41) |
| [004-02](004-edit-tab-import/02-six-tabs.md) | 004-edit-tab-import | Six tabs in the shell | none | Merged | [PR 42](https://github.com/jeanguychfal/MuffledDuck/pull/42) |
| [004-03](004-edit-tab-import/03-editor-and-takes.md) | 004-edit-tab-import | Editor and takes | none | Merged | [PR 40](https://github.com/jeanguychfal/MuffledDuck/pull/40) |
| [004-04](004-edit-tab-import/04-import-logic.md) | 004-edit-tab-import | Import logic | 004-03 | Merged | [PR 43](https://github.com/jeanguychfal/MuffledDuck/pull/43) |
| [004-05](004-edit-tab-import/05-real-engine.md) | 004-edit-tab-import | Real engine in both apps | 004-01, 004-04 | Merged | [PR 44](https://github.com/jeanguychfal/MuffledDuck/pull/44) |
| [004-06](004-edit-tab-import/06-edit-tab.md) | 004-edit-tab-import | Edit tab | 004-02, 004-04 | Merged | [PR 45](https://github.com/jeanguychfal/MuffledDuck/pull/45) |
| [004-07](004-edit-tab-import/07-pickers-whole-app.md) | 004-edit-tab-import | Pickers, whole app and documentation | 004-05, 004-06 | Merged | [PR 46](https://github.com/jeanguychfal/MuffledDuck/pull/46) |
| [004-08](004-edit-tab-import/08-device-test-clock.md) | 004-edit-tab-import | Device tests that redraw on one thread only | 004-07 | Merged | [PR 47](https://github.com/jeanguychfal/MuffledDuck/pull/47) |
| [005-01](005-mix/01-mix-library.md) | 005-mix | Mix library | none | Merged | [PR 49](https://github.com/jeanguychfal/MuffledDuck/pull/49) |
| [005-02](005-mix/02-mix-logic.md) | 005-mix | Mix logic in Kotlin | none | Merged | [PR 50](https://github.com/jeanguychfal/MuffledDuck/pull/50) |
| [005-03](005-mix/03-real-engine.md) | 005-mix | Real engine in both apps | 005-01, 005-02 | Merged | [PR 52](https://github.com/jeanguychfal/MuffledDuck/pull/52), [PR 54](https://github.com/jeanguychfal/MuffledDuck/pull/54) |
| [005-04](005-mix/04-lanes.md) | 005-mix | Lanes and texts | 005-02 | Merged | [PR 51](https://github.com/jeanguychfal/MuffledDuck/pull/51) |
| [005-05](005-mix/05-screens.md) | 005-mix | Screens | 005-04 | Merged | [PR 53](https://github.com/jeanguychfal/MuffledDuck/pull/53) |
| [005-06](005-mix/06-whole-app.md) | 005-mix | Whole app and documentation | 005-03, 005-05 | Merged | [PR 55](https://github.com/jeanguychfal/MuffledDuck/pull/55) |
| [005-07](005-mix/07-screen-on.md) | 005-mix | Screen on while a mix is prepared (found by the last review) | 005-06 | Merged | [PR 56](https://github.com/jeanguychfal/MuffledDuck/pull/56) |
| [005-08](005-mix/08-native-edited-sounds.md) | 005-mix | Edited sounds in the native libraries | none | Merged | [PR 59](https://github.com/jeanguychfal/MuffledDuck/pull/59) |
| [005-09](005-mix/09-track-data.md) | 005-mix | Tracks, time and history: data and rules in Kotlin | none | Merged | [PR 58](https://github.com/jeanguychfal/MuffledDuck/pull/58) |
| [005-10](005-mix/10-real-engine.md) | 005-mix | Real engine for the tracks | 005-08, 005-09 | Merged | [PR 62](https://github.com/jeanguychfal/MuffledDuck/pull/62) |
| [005-11](005-mix/11-tracks-controller.md) | 005-mix | The controller of the window, and its playback | 005-09 | Merged | [PR 61](https://github.com/jeanguychfal/MuffledDuck/pull/61) |
| [005-12](005-mix/12-time-line.md) | 005-mix | The time line: large view, list of tracks, navigator | 005-09 | Merged | [PR 60](https://github.com/jeanguychfal/MuffledDuck/pull/60) |
| [005-13](005-mix/13-tracks-window.md) | 005-mix | The window, the picker and the dialogs | 005-11, 005-12 | Merged | [PR 63](https://github.com/jeanguychfal/MuffledDuck/pull/63) |
| [005-14](005-mix/14-switch.md) | 005-mix | The app shows the new window | 005-10, 005-13 | Merged | [PR 64](https://github.com/jeanguychfal/MuffledDuck/pull/64) |
| [005-15](005-mix/15-clean-up.md) | 005-mix | Remove the first round, whole-app tests and documentation | 005-14 | Merged | [PR 65](https://github.com/jeanguychfal/MuffledDuck/pull/65) |
| [006-01](006-projects/01-format.md) | 006-projects | Project file format, names and disk | none | Merged | [PR 70](https://github.com/jeanguychfal/MuffledDuck/pull/70) |
| [006-02](006-projects/02-store.md) | 006-projects | The project store: save, recovery, list | 006-01 | Merged | [PR 72](https://github.com/jeanguychfal/MuffledDuck/pull/72) |
| [006-03](006-projects/03-safety-copy.md) | 006-projects | The safety copy | 006-01 | Merged | [PR 75](https://github.com/jeanguychfal/MuffledDuck/pull/75) |
| [006-04](006-projects/04-moving-tracks.md) | 006-projects | Tracks that can move to the project's copies | 006-01 | Merged | [PR 76](https://github.com/jeanguychfal/MuffledDuck/pull/76) |
| [006-05](006-projects/05-window-save-open.md) | 006-projects | The window: save, Save as, open, leave | 006-02, 006-03, 006-04 | Merged | [PR 79](https://github.com/jeanguychfal/MuffledDuck/pull/79) |
| [006-06](006-projects/06-window-the-rest.md) | 006-projects | The window: Save this sound, damaged project, waiting work | 006-05, 006-07 | Merged | [PR 81](https://github.com/jeanguychfal/MuffledDuck/pull/81) |
| [006-07](006-projects/07-projects-list.md) | 006-projects | The controller of the list of projects | 006-02, 006-03 | Merged | [PR 77](https://github.com/jeanguychfal/MuffledDuck/pull/77) |
| [006-08](006-projects/08-first-screen.md) | 006-projects | First screen of the Edit tab | 006-06 | Merged | [PR 85](https://github.com/jeanguychfal/MuffledDuck/pull/85) |
| [006-09](006-projects/09-window-screen.md) | 006-projects | The window's bar, second line, dialogs and picker | 006-06 | Merged | [PR 87](https://github.com/jeanguychfal/MuffledDuck/pull/87) |
| [006-10](006-projects/10-both-apps.md) | 006-projects | Both apps, whole-app tests and documentation | 006-08, 006-09 | Merged | [PR 90](https://github.com/jeanguychfal/MuffledDuck/pull/90) |
| [006-11](006-projects/11-with-autotune.md) | 006-projects | Projects and autotune together | 006-10, 007 in `main` | Merged | [PR 91](https://github.com/jeanguychfal/MuffledDuck/pull/91) |
| [007-01](007-autotune/01-marks.md) | 007-autotune | Marks of the periods | none | Merged | [PR 67](https://github.com/jeanguychfal/MuffledDuck/pull/67) |
| [007-02](007-autotune/02-notes.md) | 007-autotune | Notes of a recording | 007-01 | Merged | [PR 73](https://github.com/jeanguychfal/MuffledDuck/pull/73) |
| [007-03](007-autotune/03-moving.md) | 007-autotune | Moving the notes | 007-02 | Merged | [PR 74](https://github.com/jeanguychfal/MuffledDuck/pull/74) |
| [007-04](007-autotune/04-data-and-rules.md) | 007-autotune | Data and rules in Kotlin | none | Merged | [PR 66](https://github.com/jeanguychfal/MuffledDuck/pull/66) |
| [007-05](007-autotune/05-real-engine.md) | 007-autotune | Real engine | 007-03, 007-04 | Merged | [PR 78](https://github.com/jeanguychfal/MuffledDuck/pull/78) |
| [007-06](007-autotune/06-controller.md) | 007-autotune | Controller | 007-04 | Merged | [PR 68](https://github.com/jeanguychfal/MuffledDuck/pull/68) |
| [007-07](007-autotune/07-key-dialog.md) | 007-autotune | Key dialog and texts | 007-04 | Merged | [PR 69](https://github.com/jeanguychfal/MuffledDuck/pull/69) |
| [007-08](007-autotune/08-window.md) | 007-autotune | The window with Autotune | 007-06, 007-07 | Merged | [PR 71](https://github.com/jeanguychfal/MuffledDuck/pull/71) |
| [007-09](007-autotune/09-part-1-complete.md) | 007-autotune | Part 1 complete in both apps | 007-05, 007-08 | Merged | [PR 80](https://github.com/jeanguychfal/MuffledDuck/pull/80) |
| [007-10](007-autotune/10-bars.md) | 007-autotune | Notes as bars, in Kotlin | 007-09 | Merged | [PR 82](https://github.com/jeanguychfal/MuffledDuck/pull/82) |
| [007-11](007-autotune/11-commands.md) | 007-autotune | Commands of part 2 | 007-10 | Merged | [PR 83](https://github.com/jeanguychfal/MuffledDuck/pull/83) |
| [007-12](007-autotune/12-note-view.md) | 007-autotune | Large view with notes | 007-10 | Merged | [PR 84](https://github.com/jeanguychfal/MuffledDuck/pull/84) |
| [007-13](007-autotune/13-window-part-2.md) | 007-autotune | The window with notes | 007-11, 007-12 | Merged | [PR 86](https://github.com/jeanguychfal/MuffledDuck/pull/86) |
| [007-14](007-autotune/14-part-2-complete.md) | 007-autotune | Part 2 complete in both apps | 007-13 | Merged | [PR 88](https://github.com/jeanguychfal/MuffledDuck/pull/88) |
| [008-01](008-sound-tools/01-repeat-layer.md) | 008-sound-tools | The Repeat edit in the native library | none | Merged | `task/008-sound-tools-01` |
| [008-02](008-sound-tools/02-data.md) | 008-sound-tools | Repeat as data, and time through copies | none | Merged | `task/008-sound-tools-02` |
| [008-03](008-sound-tools/03-project-file.md) | 008-sound-tools | Project file, version 3 | 008-02 | Merged | `task/008-sound-tools-03` |
| [008-04](008-sound-tools/04-bridge.md) | 008-sound-tools | Repeat with the real library | 008-01, 008-02 | Merged | `task/008-sound-tools-04` |
| [008-05](008-sound-tools/05-repeat-tool.md) | 008-sound-tools | The Repeat tool | 008-02 | Merged | `task/008-sound-tools-05` |
| [008-06](008-sound-tools/06-window.md) | 008-sound-tools | The window: Tools and Repeat | 008-05 | Merged | `task/008-sound-tools-06` |
| [008-07](008-sound-tools/07-both-apps.md) | 008-sound-tools | Repeat complete in both apps | 008-03, 008-04, 008-06 | Merged | `task/008-sound-tools-07` |
| [008-14](008-sound-tools/14-tempo-library.md) | 008-sound-tools | Tempo library, and the `stretch` command | none | Merged | `task/008-sound-tools-14` |
| [008-23](008-sound-tools/23-beat-library.md) | 008-sound-tools | Beat library, and the `match` command | 008-14 | Merged | `task/008-sound-tools-23` |
| [008-08](008-sound-tools/08-volume-layer.md) | 008-sound-tools | The Volume edit and the loudness of a sound | 008-01 | Merged | `task/008-sound-tools-08` |
| [008-09](008-sound-tools/09-volume-data.md) | 008-sound-tools | Volume as data, the sound finder, project file version 4 | 008-05 | Merged | `task/008-sound-tools-09` |
| [008-10](008-sound-tools/10-volume-bridge.md) | 008-sound-tools | Volume with the real library | 008-08, 008-09 | Merged | `task/008-sound-tools-10` |
| [008-11](008-sound-tools/11-volume-tool.md) | 008-sound-tools | The Volume tool | 008-09 | Merged | `task/008-sound-tools-11` |
| [008-12](008-sound-tools/12-volume-window.md) | 008-sound-tools | The window: Volume | 008-11 | Merged | `task/008-sound-tools-12` |
| [008-29](008-sound-tools/29-sound-finder-after-a-fade.md) | 008-sound-tools | Sounds are found after a fade | 008-11 | Merged | `task/008-sound-tools-29` |
| [008-20](008-sound-tools/20-save-turned-down.md) | 008-sound-tools | Save this sound turned down when it is too loud | 008-10, 008-12 | Merged | `task/008-sound-tools-20` |
| [008-13](008-sound-tools/13-volume-both-apps.md) | 008-sound-tools | Volume complete in both apps | 008-20 | Merged | `task/008-sound-tools-13` |
| [008-15](008-sound-tools/15-tempo-data.md) | 008-sound-tools | Tempo as data, and project file version 5 | 008-13 | Merged | `task/008-sound-tools-15` |
| [008-16](008-sound-tools/16-tempo-bridge.md) | 008-sound-tools | Tempo with the real library | 008-14, 008-15 | Merged | `task/008-sound-tools-16` |
| [008-17](008-sound-tools/17-tempo-tool.md) | 008-sound-tools | The Tempo tool | 008-14, 008-15 | Merged | `task/008-sound-tools-17` |
| [008-18](008-sound-tools/18-tempo-window.md) | 008-sound-tools | The window: Tempo | 008-17 | Merged | `task/008-sound-tools-18` |
| [008-21](008-sound-tools/21-splice-search.md) | 008-sound-tools | Splices prepared before play | 008-16, 008-17 | Merged | `task/008-sound-tools-21` |
| [008-19](008-sound-tools/19-tempo-both-apps.md) | 008-sound-tools | Tempo complete in both apps | 008-16, 008-18, 008-21 | Merged | `task/008-sound-tools-19` |
| [008-22](../adr/0016-sound-tools.md#tasks) | 008-sound-tools | Plans on 4 threads, only if eight tracks need more than 20 s | 008-19 | Waiting | |
| [008-24](008-sound-tools/24-beat-bridge.md) | 008-sound-tools | The beats with the real library | 008-23 | Merged | `task/008-sound-tools-24` |
| [008-25](008-sound-tools/25-match-tool.md) | 008-sound-tools | The Match tool | 008-24 | Merged | `task/008-sound-tools-25` |
| [008-26](008-sound-tools/26-match-window.md) | 008-sound-tools | The window: Match | 008-25 | Merged | `task/008-sound-tools-26` |
| [008-27](008-sound-tools/27-beat-lines.md) | 008-sound-tools | The window: beat lines | 008-26 | Merged | `task/008-sound-tools-27` |
| [008-28](008-sound-tools/28-match-both-apps.md) | 008-sound-tools | Automatic tempo complete in both apps | 008-27 | Merged | `task/008-sound-tools-28` |
| [009-01](../PRODUCT.md#009-cleanup) | 009-cleanup | Shared test setup | none | Merged | [PR 100](https://github.com/jeanguychfal/MuffledDuck/pull/100) |
| [009-02](../PRODUCT.md#009-cleanup) | 009-cleanup | One search class | 009-01 | Merged | `claude/009-search-class` |
| [009-03](../PRODUCT.md#009-cleanup) | 009-cleanup | Audio maths once | none | Merged | [PR 99](https://github.com/jeanguychfal/MuffledDuck/pull/99) |
| [009-04](009-cleanup/04-shared-words.md) | 009-cleanup | Shared data in `model`, and the test that refuses a loop | 009-01, 009-02 | Merged | `feature/009-cleanup-loops` |
| [009-05](009-cleanup/05-recording-only.md) | 009-cleanup | Recording only records | 009-04 | Merged | `feature/009-cleanup-record` |
| [009-06](009-cleanup/06-tested-alone.md) | 009-cleanup | The window and the import tested alone | 009-05 | Merged | `feature/009-cleanup-window` |
| [010-01](010-tempo-marks/01-search.md) | 010-tempo-marks | The beats of every track as soon as Tempo opens | none | Merged | [PR 107](https://github.com/jeanguychfal/MuffledDuck/pull/107) |
| [010-02](010-tempo-marks/02-lines-on-screen.md) | 010-tempo-marks | Lines, "no clear beat" and progress on the screen | 010-01 | Merged | [PR 108](https://github.com/jeanguychfal/MuffledDuck/pull/108) |
| [010-03](010-tempo-marks/03-marks-library.md) | 010-tempo-marks | The library that turns marks into lines | none | Merged | [PR 106](https://github.com/jeanguychfal/MuffledDuck/pull/106) |
| [010-04](010-tempo-marks/04-marks-in-the-track.md) | 010-tempo-marks | Marks in the track, and Match with them | 010-02, 010-03 | Merged | [PR 109](https://github.com/jeanguychfal/MuffledDuck/pull/109) |
| [010-05](010-tempo-marks/05-marks-on-screen.md) | 010-tempo-marks | The button, the marks and the next place on the screen | 010-04 | Merged | [PR 112](https://github.com/jeanguychfal/MuffledDuck/pull/112) |
| [010-06](010-tempo-marks/06-keep-marks.md) | 010-tempo-marks | Marks in the project | 010-04 | Merged | [PR 113](https://github.com/jeanguychfal/MuffledDuck/pull/113) |
| [010-07](010-tempo-marks/07-bpm.md) | 010-tempo-marks | The tempo in BPM | 010-05 | Merged | [PR 118](https://github.com/jeanguychfal/MuffledDuck/pull/118) |
| [010-08](010-tempo-marks/08-match-help.md) | 010-tempo-marks | One mark, and what Match says | 010-05 | Merged | [PR 115](https://github.com/jeanguychfal/MuffledDuck/pull/115) |
| [010-09](010-tempo-marks/09-move-marks.md) | 010-tempo-marks | Drag a mark, and the spoken actions | 010-07, 010-08 | Merged | [PR 123](https://github.com/jeanguychfal/MuffledDuck/pull/123) |
| [010-10](010-tempo-marks/10-varying-engine.md) | 010-tempo-marks | A tempo that varies, in the engine | none | Merged | [PR 114](https://github.com/jeanguychfal/MuffledDuck/pull/114) |
| [010-11](010-tempo-marks/11-even-out.md) | 010-tempo-marks | Even out, and where each frame is heard | 010-07, 010-09, 010-10 | Merged | [PR 120](https://github.com/jeanguychfal/MuffledDuck/pull/120) |
| [010-12](010-tempo-marks/12-keep-even.md) | 010-tempo-marks | Even out in the project | 010-11 | Merged | [PR 124](https://github.com/jeanguychfal/MuffledDuck/pull/124) |
| [010-13](010-tempo-marks/13-even-screen.md) | 010-tempo-marks | Even out on the screen | 010-11 | Merged | [PR 126](https://github.com/jeanguychfal/MuffledDuck/pull/126) |
| [010-14](010-tempo-marks/14-count.md) | 010-tempo-marks | Count double, Count half | 010-13 | Merged | [PR 130](https://github.com/jeanguychfal/MuffledDuck/pull/130) |
| [010-15](../devlog/010-15.md) | 010-tempo-marks | Marks go onto whole beats of the reference (bug of slice 2, no task file) | 010-05 | Merged | [PR 119](https://github.com/jeanguychfal/MuffledDuck/pull/119) |
| [010-16](../devlog/010-16.md) | 010-tempo-marks | **Repeat** on an evened track stays within 31 minutes (no task file) | 010-12 | Merged | [PR 127](https://github.com/jeanguychfal/MuffledDuck/pull/127) |
| [010-17](010-tempo-marks/17-sections-in-the-track.md) | 010-tempo-marks | Sections in the track | slice 7 | Merged | [PR 132](https://github.com/jeanguychfal/MuffledDuck/pull/132) |
| [010-18](010-tempo-marks/18-count-beside-a-neighbor.md) | 010-tempo-marks | Count the beats of a section by its neighbor | 010-15 | Merged | [PR 128](https://github.com/jeanguychfal/MuffledDuck/pull/128) |
| [010-19](010-tempo-marks/19-keep-sections.md) | 010-tempo-marks | Sections in the project | 010-17 | Merged | [PR 133](https://github.com/jeanguychfal/MuffledDuck/pull/133) |
| [010-20](010-tempo-marks/20-split-and-join.md) | 010-tempo-marks | Split, join, and a BPM for each section | 010-17, 010-18 | Merged | [PR 134](https://github.com/jeanguychfal/MuffledDuck/pull/134) |
| [010-21](010-tempo-marks/21-sections-on-screen.md) | 010-tempo-marks | Sections on the screen | 010-20 | Merged | [PR 136](https://github.com/jeanguychfal/MuffledDuck/pull/136) |
| [010-22](010-tempo-marks/22-match-sections-engine.md) | 010-tempo-marks | Match a track with sections: the engine | 010-18 | Merged | [PR 135](https://github.com/jeanguychfal/MuffledDuck/pull/135) |
| [010-23](010-tempo-marks/23-match-by-section.md) | 010-tempo-marks | Match by section | 010-21, 010-22 | Merged | [PR 139](https://github.com/jeanguychfal/MuffledDuck/pull/139) |
| [010-24](010-tempo-marks/24-even-out-a-section.md) | 010-tempo-marks | Even out one section | 010-21 | Merged | [PR 138](https://github.com/jeanguychfal/MuffledDuck/pull/138) |
| [010-25](010-tempo-marks/25-where-to-split.md) | 010-tempo-marks | Where to split | 010-23, 010-24 | Merged | [PR 140](https://github.com/jeanguychfal/MuffledDuck/pull/140) |
| [011-01](011-match-lines/01-engine.md) | 011-match-lines | The engine that matches line by line |  | Merged | [PR 145](https://github.com/jeanguychfal/MuffledDuck/pull/145) |
| [011-02](011-match-lines/02-one-leader.md) | 011-match-lines | One leader, and all the tracks follow |  | Merged | [PR 144](https://github.com/jeanguychfal/MuffledDuck/pull/144) |
| [011-03](011-match-lines/03-line-by-line.md) | 011-match-lines | Match all, line by line | 011-01, 011-02 | Merged | [PR 146](https://github.com/jeanguychfal/MuffledDuck/pull/146) |
| [011-04](011-match-lines/04-see-what-is-together.md) | 011-match-lines | See which tracks are together | 011-03 | Merged | [PR 148](https://github.com/jeanguychfal/MuffledDuck/pull/148) |
| [011-05](011-match-lines/05-remarks.md) | 011-match-lines | Remarks of the reviews of part 1 | 011-04 | Todo | |
