# Task 005-08: Edited sounds in the native libraries

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-08`
- **ADR:** [0012](../../adr/0012-tracks-as-data.md), sections "Sound", API (C++), Tests
- **Design:** [005](../../design/005-mix.md), "Editing a track", "Export"
- **Needs:** none
- **In parallel with:** 09

## Goal

The C++ side can read the shape of a file with a list of edits, and mix edited sounds over a range. No file stays open. Nothing uses it yet.

## Files

Only these may change, plus the dev log `docs/devlog/005-08.md`.

- Create `edit/include/muffledduck/edit/EditedSound.hpp`, `edit/src/EditedSound.cpp`, `bridge/include/muffledduck/bridge/TrackSound.hpp`, `bridge/src/TrackSound.cpp`,
  `tests/edit/EditedSoundTest.cpp`, `tests/bridge/TrackSoundTest.cpp`
- Change `bridge/include/muffledduck/bridge/{MixWriter,EditHost}.hpp`, `bridge/src/{MixWriter,EditHost,SoundImport}.cpp`, `edit/CMakeLists.txt`, `bridge/CMakeLists.txt`,
  `tests/CMakeLists.txt`, `tests/bridge/MixWriterTest.cpp`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

1. `editedSound` against `EditSession`: `==` for each kind, and for ten mixed edits, at 44.1 and 48 kHz, in blocks of 1, 77 and 65536 frames. Without edits, the same object. A refused edit and a null original throw.
2. `readTrack`: every case of `EditHostTest` that is not about undo or writing (limits, stereo, damaged, name with an emoji, no path in the message), the lengths, the peaks after edits; the file can be deleted right after.
3. `MixWriter`: an edited sound at 0 dB equals `editedSound` in all 24-bit values; a range equals the same part of the whole, `==`, starting in a fade, in a converted sound and in silence; an end past the
   last sound; an empty range; a refused edit gives the index of its sound; loud only outside the range: not turned down.

## To do

1. `editedSound`: an `ISampleSource` that owns an `EditSession` with the edits applied.
2. `readTrack`, with the constants of `EditHost`, which then takes them from `TrackSound.hpp`; so does `SoundImport.cpp`.
3. `Sound::edits` (last field, so that `MixJni.cpp` compiles unchanged) and `Range` in `MixWriter`. Every pass goes over the range only.

## Done when

- [ ] AC11, AC12, AC24 to AC26, for the native side; 003 AC16 to AC19 still pass
- [ ] `ctest --preset dev` passes; no existing test of `edit`, `mix` or `bridge` is removed; `MixJni.cpp` is unchanged
- [ ] Reviewer approved, dev log written

## Out of scope

JNI, Kotlin, deleting `EditHost`, parallel reading.
