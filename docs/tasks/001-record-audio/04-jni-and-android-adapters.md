# Task 001-04: JNI for takes, and the Android classes

- **Feature branch:** `feature/001-record-audio`
- **Task branch:** `task/001-record-audio-04`
- **ADR:** [0005](../../adr/0005-recording-in-the-app.md), sections "Playback", "Screen on and sharing", "API" (with "Native side") and "Tests"
- **Design:** none
- **Needs:** 001-02, 001-03

## Goal

The real implementations behind the interfaces of task 03: takes through JNI, call detection, playback and sharing.

## Files

Only these may change, plus the dev log `docs/devlog/001-04.md`.

- `android/app/src/main/cpp/TunerHost.hpp`: change
- `android/app/src/main/cpp/TunerHost.cpp`: change
- `android/app/src/main/cpp/JniBridge.cpp`: change
- `android/app/src/main/cpp/CMakeLists.txt`: change, link `muffledduck::io`
- `android/app/src/main/java/com/muffledduck/app/audio/NativeTunerEngine.kt`: change, implements `RecorderEngine`
- `android/app/src/main/java/com/muffledduck/app/record/AndroidCallMonitor.kt`: create
- `android/app/src/main/java/com/muffledduck/app/record/AndroidFilePlayer.kt`: create
- `android/app/src/main/java/com/muffledduck/app/record/AndroidRecordingSharer.kt`: create
- `android/app/src/main/res/xml/recording_paths.xml`: create
- `android/app/src/main/AndroidManifest.xml`: change, `FileProvider`
- `android/app/src/debug/AndroidManifest.xml`: create, `MODIFY_AUDIO_SETTINGS` for tests only
- `android/app/src/androidTest/java/com/muffledduck/app/NativeRecorderTest.kt`: create
- `android/app/src/androidTest/java/com/muffledduck/app/AndroidFilePlayerTest.kt`: create

## To do

1. Add `TakeRecorder` to `TunerHost` with the member order and locking of "Native side". Paths cross JNI as UTF-8 byte arrays. No C++ exception crosses JNI.
2. `wavDurationMs` never rounds a file with sound down to 0: `RecordingStore.recover()` deletes a take of 0 ms.
3. Implement the three `Android*` classes.
4. Write the emulator tests: 3 s of the 440 Hz test tone through JNI, recovery of a copied `.part` file, `AndroidFilePlayer` opening and seeking in a 24-bit file.

## Done when

- [ ] AC33 (sharing part), AC26 (focus and headphones part), AC12 (call detection part)
- [ ] No new permission in the release manifest
- [ ] The `Android APK` job passes on the pushed branch
- [ ] The emulator tests are written. They run when the Production Manager starts CI by hand after the merge
- [ ] Reviewer approved, dev log written

## Out of scope

Wiring in `MuffledDuckApplication`, controllers, screens.
