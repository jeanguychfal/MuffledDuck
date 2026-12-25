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
| [006-11](006-projects/11-with-autotune.md) | 006-projects | Projects and autotune together | 006-10, 007 in `main` | In review | [PR 91](https://github.com/jeanguychfal/MuffledDuck/pull/91) |
