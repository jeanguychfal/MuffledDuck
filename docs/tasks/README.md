# Task board

Kept by the Production Manager. Status: `Waiting` · `Ready` · `In progress` · `In review` · `Merged` ·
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
| [001-12](001-record-audio/12-silent-leave-and-error-log.md) | 001-record-audio | No notice after leaving the app, and a log line for every handled error | 001-09 | In review | [PR 19](https://github.com/jeanguychfal/MuffledDuck/pull/19) |
