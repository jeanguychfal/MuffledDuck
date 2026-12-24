# Task 004-01: Native import

- **Feature branch:** `feature/003-waveform-editing` (shared with 003, as the PO asked)
- **Task branch:** `task/004-edit-tab-import-01`
- **ADR:** [0010](../../adr/0010-edit-tab-import.md), sections "Sound", "A part is missing", API, Tests
- **Design:** [004](../../design/004-edit-tab-import.md)
- **Needs:** nothing

## Goal

A WAV, MP3 or FLAC file becomes a mono 24-bit WAV, by steps of 1 second of sound, in C++.

## Files

Only these may change, plus the dev log `docs/devlog/004-01.md`.

- Create `cmake/miniaudio/{CMakeLists.txt,MiniaudioImplementation.cpp}`, `io/include/muffledduck/io/SoundStream.hpp`, `io/src/SoundFile.cpp`,
  `bridge/include/muffledduck/bridge/SoundImport.hpp`, `bridge/src/SoundImport.cpp`, `tests/io/SoundFileTest.cpp`, `tests/bridge/SoundImportTest.cpp`,
  `tests/sounds/{README.md,tone.mp3,tone.flac,long.mp3,long.flac}`
- Change `CMakeLists.txt`, `io/CMakeLists.txt`, `io/src/WavFormat.hpp`, `audio/CMakeLists.txt`, `audio/src/{MiniaudioCaptureSource,MiniaudioOutput}.cpp`, `bridge/CMakeLists.txt`,
  `bridge/include/muffledduck/bridge/EditHost.hpp`, `bridge/src/EditHost.cpp`, `tests/CMakeLists.txt`, `.gitattributes` (the new endings are binary)
- Delete `audio/src/{MiniaudioConfig.hpp,MiniaudioImplementation.cpp}`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/` = `android/app/src/main/java/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`,
`AD/` = `android/app/src/androidTest/java/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` = `apps/pc/src/test/kotlin/com/muffledduck/app/`.

## To do

1. miniaudio becomes a CMake target of its own, with its settings, used by `audio` and by the new `md_io_sound`.
2. `openSoundFile` and `SoundImport`, as in the API.
3. The four test sounds, with the commands that make them. If FFmpeg is not in the container, install it with `apt-get`.

## Done when

- [ ] AC14, AC15, AC22 and AC28 for what this library does
- [ ] The phone builds: the `Android APK` job passes, since `audio` changes (run CI by hand if the push does not start it)
- [ ] `Core (Windows MSVC)` passes
- [ ] Reviewer approved, dev log written

## Out of scope

JNI, Kotlin.
