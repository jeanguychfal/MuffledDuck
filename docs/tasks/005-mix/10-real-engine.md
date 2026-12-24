# Task 005-10: Real engine for the tracks

- **Feature branch:** `feature/005-mix`
- **Task branch:** `task/005-mix-10`
- **ADR:** [0012](../../adr/0012-tracks-as-data.md), sections API (`TrackJni.cpp`), Tests (`NativeTracksTest`)
- **Design:** [005](../../design/005-mix.md), "Listening", "Export"
- **Needs:** 005-08, 005-09
- **In parallel with:** 11 or 12

## Goal

`NativeTrackEngine` works with the real library in both apps. It is given to the apps by task 14.

## Files

Only these may change, plus the dev log `docs/devlog/005-10.md`.

- Create `bridge/jni/TrackJni.cpp`, `S/tracks/NativeTrackEngine.kt`, `PT/tracks/NativeTracksTest.kt`
- Change `apps/pc/native/CMakeLists.txt`, `android/app/src/main/cpp/CMakeLists.txt`
- From the review of 005-08: `bridge/src/{MixWriter,TrackSound}.cpp`, `tests/bridge/{MixWriterTest,TrackSoundTest}.cpp`

Short names: `S/` = `shared/src/main/kotlin/com/muffledduck/app/`, `F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`,
`A/`, `AT/`, `AD/` = `android/app/src/{main,test,androidTest}/java/com/muffledduck/app/`, `P/`, `PT/` = `apps/pc/src/{main,test}/kotlin/com/muffledduck/app/`.

## Tests to write first

`NativeTracksTest`, through `NativeTrackEngine`, with `programOf` and `Placing`, no controller:

1. What `NativeEditingTest` and `NativeMixTest` check today, for this engine: names with an emoji, a sound gone, changed or damaged, a target that cannot be written, levels, `durable`.
2. AC11: a click in a recording stays at the same sample of the mix after *Trim* and after a *Cut* at the start; in a converted track, within one.
3. AC24: the same program written twice, durable and not: identical files. AC25: an untouched 24-bit track alone has identical samples.
4. AC12: the recordings keep their bytes and can be deleted right after each call. AC26: too loud, with its dB.
5. A selection that begins in a fade equals the same part of the whole.
6. 8 tracks of 2 minutes, one with 5 edits, in under 3 s.

## To do

1. `TrackJni.cpp` as `MixJni.cpp`: no logic, failures logged by class only. Refused: arrays of different lengths, a negative number, edits not in threes, an unknown kind.
2. Add it to both native libraries, beside `EditJni.cpp` and `MixJni.cpp`, which stay until task 15.
3. From the review of 005-08: a C++ test for a range entirely before the first sound (silence, no failure), and one for a truncated file, read and
   mixed with edits; `MixWriter.cpp` uses the rate limits of `TrackSound.hpp`; no peak is infinite or NaN, whatever a float file holds.

## Done when

- [ ] AC11, AC12, AC24 to AC26, with the real library
- [ ] Built with GCC and Clang here, and with MSVC by a run with `scope=pc-windows`
- [ ] Reviewer approved, dev log written

## Out of scope

The controller, giving the engine to the apps, screens.
