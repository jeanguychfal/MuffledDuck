# Testing the tuner and spectrum on a PC

Everything in plan v1 that is not Android-specific runs on the PC: the C++ unit tests, the
`muffledduck-cli` tools (`pitch` on WAV files, live `tuner` in the terminal) and the desktop app
(`muffledduck-desktop`, with Tuner, Spectrum and Settings tabs). The PC uses the **same engine** as
the phone (`dsp/`, `profiles/`, `engine/`); only the microphone adapter differs (miniaudio here, Oboe
on Android).

Commands are given for **Windows** (`.bat` scripts, Visual Studio) first, then Linux.

- [1. Get the programs](#1-get-the-programs)
- [2. Unit tests](#2-unit-tests)
- [3. Pitch of WAV files (CLI)](#3-pitch-of-wav-files-cli)
- [4. Live tuner in the terminal (CLI)](#4-live-tuner-in-the-terminal-cli)
- [5. Desktop app: tuner and spectrum](#5-desktop-app-tuner-and-spectrum)
- [6. Your own recordings (golden files)](#6-your-own-recordings-golden-files)
- [7. Cross-checks with the phone](#7-cross-checks-with-the-phone)
- [8. Linux](#8-linux)
- [Troubleshooting](#troubleshooting)

---

## 1. Get the programs

### Option A: build them (recommended for development)

Needs **Visual Studio 2022** with *Desktop development with C++*, and **Git** on the PATH (Visual
Studio's installer includes it). The first build needs internet: CMake downloads Dear ImGui, ImPlot,
GLFW, miniaudio and pocketfft (pinned versions), then caches them in `build\windows`.

```bat
build.bat
```

It configures, builds (Release) and runs all unit tests. The programs end up in:

| Program | Path |
|---|---|
| CLI | `build\windows\apps\cli\Release\muffledduck-cli.exe` |
| Desktop app | `build\windows\apps\desktop\Release\muffledduck-desktop.exe` |

`run.bat <arguments>` runs the CLI, `run_desktop.bat <arguments>` starts the desktop app.

In Visual Studio (`generate_vs.bat` opens the solution), **F5** starts `muffledduck-desktop`.
To debug the CLI instead, right-click `muffledduck-cli` → *Set as Startup Project*; its F5 arguments
are `tuner --synth 110 --timbre guitar --seconds 10`.

### Option B: download them from CI (no compiler needed)

GitHub → **Actions** → the latest run of the branch → **Artifacts** → **muffledduck-windows** (zip
with both `.exe` files). They need the *Microsoft Visual C++ Redistributable* (already there if Visual
Studio is installed; otherwise get *vc_redist.x64.exe* from Microsoft).

---

## 2. Unit tests

`build.bat` runs them. Expected end of the output:

```
100% tests passed, 0 tests failed out of 152
The following tests did not run:
    GoldenRecordings.EachRecordingGivesTheNoteInItsName (Skipped)
```

The skipped test waits for your own recordings ([section 6](#6-your-own-recordings-golden-files)).
In Visual Studio: *Test → Test Explorer* lists every test (FFT against pocketfft, YIN accuracy,
ring buffer stress test, engine with synthetic signals, ...) and can debug one at a time.

What they cover, by plan step:

| Plan step | Tests (in `tests/`) |
|---|---|
| 0 Setup | `dsp/SignalGeneratorTest`, `io/WavFileTest` |
| 1 Pitch on WAV | `dsp/YinPitchDetectorTest` (A4 ±1 cent, +7 cents, octave errors, noise, silence, E2, C8, A0), `dsp/NoteMathTest`, `dsp/MedianFilterTest`, `dsp/PitchStabilizerTest`, `engine/OfflineAnalysisTest` |
| 2 Live tuner | `engine/SpscRingBufferTest` (wrap-around, overrun, underrun, two-thread stress), `engine/TripleBufferTest`, `engine/AnalysisEngineTest` (whole engine fed by synthetic signals, with and without threads) |
| 3 Spectrum | `dsp/FftTest` (vs pocketfft, inverse, Parseval), `dsp/WindowTest`, `dsp/SpectrumAnalyzerTest` |
| 4 Profiles | `profiles/InstrumentProfileTest` (written D5 = concert C4, A4 setting, windows cover the lowest note, guitar strings) |

---

## 3. Pitch of WAV files (CLI)

The CLI can generate instrument-like test tones, so you can try this without a recording.

```bat
run.bat --tone 82.41 --timbre guitar --seconds 2 guitar_E2.wav
run.bat pitch --instrument guitar guitar_E2.wav
```

Expected: `guitar_E2.wav: E2      82.41 Hz    +0 cents  (string 6 E2 +0 cents)  [98/100 frames voiced]`

| Try | Command | Expected |
|---|---|---|
| Tenor sax, written pitch | `run.bat --tone 233.08 --timbre sax --seconds 1 sax.wav` then `run.bat pitch --instrument tenor-sax sax.wav` | `A#3 233.09 Hz +0 cents (written C5 for tenor-sax)` |
| Piano, lowest key | `run.bat --tone 27.5 --timbre piano --seconds 2 a0.wav` then `run.bat pitch --instrument piano a0.wav` | `A0`, a few cents sharp (the test tone imitates a piano's stretched partials) |
| Detuned note | `run.bat --tone 446 --seconds 1 sharp.wav` then `run.bat pitch sharp.wav` | `A4 ... +23 cents` |
| Another A4 | `run.bat pitch --a4 442 sharp.wav` | `A4 ... +16 cents` |
| Frame by frame | `run.bat pitch --frames guitar_E2.wav` | one line per 20 ms: time, note, Hz, cents, confidence, level |

Any WAV file works (16-bit, 24-bit or float, mono or stereo, any sample rate), including your own
recordings. Phone recorders often save `.m4a`: convert with Audacity (*File → Export → WAV*).

---

## 4. Live tuner in the terminal (CLI)

```bat
run.bat tuner --list-devices
run.bat tuner
```

The line refreshes about 20 times a second:

```
A2    [--------------------|-----------^--------]  +31 c    112.00 Hz  string 5  +31 c
```

`|` is in tune, `^` is your pitch (−50 to +50 cents). **Ctrl+C** stops and prints how many samples
were dropped (should be 0).

| Try | Command |
|---|---|
| Microphone, guitar (default) | `run.bat tuner` |
| Another microphone | `run.bat tuner --device 2` (number from `--list-devices`) |
| Tenor sax (shows the written note, then `(concert ...)`) | `run.bat tuner --instrument tenor-sax` |
| Piano (note only) | `run.bat tuner --instrument piano` |
| Orchestra at 442 Hz | `run.bat tuner --a4 442` |
| No microphone: test tone | `run.bat tuner --synth 110 --timbre guitar` |
| A recording, looped at real-time speed | `run.bat tuner --wav guitar_E2.wav` |
| One line per reading (to copy into a bug report) | `run.bat tuner --lines --seconds 5` |

With a microphone, play or sing a sustained note, or whistle. A guitar string should settle within
about 0.1 s and stay steady; the note should not flicker between two names when you are between them
(hysteresis).

---

## 5. Desktop app: tuner and spectrum

```bat
run_desktop.bat
```

(or F5 in Visual Studio). The window has three tabs sharing one engine. The FFT only runs while the
**Spectrum** tab is open.

### Checklist

1. **Tuner tab, microphone.** Play a note: big note name (green within ±5 cents, amber within ±15,
   red beyond), cents and Hz, the needle, and on the right the pitch over the last 10 s.
   The status line shows the input, the instrument, A4, the sample rate and the input level.
2. **Settings → Input → Test tone.** Move *Frequency* and *Detune*: the note and needle follow;
   *Detune +20* reads +20 cents. Change *Timbre* (sine, guitar, sax, piano).
3. **Settings → Instrument.**
   - Guitar: the open string you are tuning and its offset (*string 5 (A2) +31 cents*), shown when
     the note is within a semitone of a string.
   - Tenor sax: the **written** note in big letters, *written pitch (concert ...)* below. Untick
     *Show written pitch* to see concert pitch.
   - Piano: *piano: note detection only*; the colour stays blue (no tuning advice).
4. **A4.** Test tone 440 Hz, A4 slider at 442: the tuner reads about −7.8 cents. *440* resets it.
5. **Spectrum tab.** The log-frequency spectrum with harmonics 1–8 marked from the detected
   fundamental, and the spectrogram scrolling below. Compare timbres: sine (one peak), guitar
   (falling harmonics), sax (2nd and 3rd louder than the fundamental), piano (upper partials slightly
   to the right of the markers: inharmonicity). Then your real instruments.
6. **Window size.** Make the window narrow: the Tuner tab stacks the reading above the history.
7. **WAV file input.** *Settings → Input → WAV file*, type a path, *Load*.
8. **Status.** *Settings → Status*: received samples grow, *dropped* stays 0.

Start options (also for shortcuts): `--synth HZ`, `--timbre sine|guitar|sax|piano`, `--wav FILE`,
`--instrument guitar|tenor-sax|piano`, `--a4 HZ`, `--tab tuner|spectrum|settings`.

---

## 6. Your own recordings (golden files)

Plan step 1 is done when your own guitar, sax and piano recordings give the right note.

1. Record 1–3 s of one sustained note per instrument (phone or PC), save as WAV.
2. Name it `<instrument>_<note>.wav` with the **concert** note: `guitar_E2.wav`, `tenor-sax_C4.wav`
   (that is the written D5 fingering), `piano_A0.wav`. Details in `tests/golden/README.md`.
3. Check it: `run.bat pitch --instrument guitar tests\golden\guitar_E2.wav`.
4. Copy it into `tests\golden\` and run `build.bat`: the golden test now checks it on every build
   (also in CI once committed: WAV files in that folder are tracked by git).

---

## 7. Cross-checks with the phone

The PC and the phone use the same engine, so they should agree:

- Open the phone's **Piano** tool and hold A4 near the PC microphone: the PC tuner reads **A4,
  about 0 cents** (440 Hz).
- Play `guitar_E2.wav` (or any test tone the CLI made) on the PC speakers: the phone's **Tuner**
  reads the same note as `run.bat pitch` printed for that file.
- Phone in **Settings → Input → Test tone**: the phone analyses its built-in tone without the
  microphone, as the desktop app does with *Test tone*.

---

## 8. Linux

Requirements: CMake 3.22+, a C++20 compiler, Ninja, Git, and for the desktop app
`libglfw3-dev libgl-dev` (Ubuntu/Debian; GLFW is built from source if not installed).
For tests offline, `libgtest-dev` avoids a download.

```bash
cmake --preset dev && cmake --build --preset dev && ctest --preset dev
cli=./build/dev/apps/cli/muffledduck-cli
$cli --tone 82.41 --timbre guitar --seconds 2 guitar_E2.wav
$cli pitch --instrument guitar guitar_E2.wav
$cli tuner                     # microphone (ALSA/PulseAudio/PipeWire)
./build/dev/apps/desktop/muffledduck-desktop --synth 110 --timbre guitar
```

Without the GUI dependencies, configure with `-DMD_BUILD_DESKTOP_GUI=OFF`.

---

## Troubleshooting

| Problem | Fix |
|---|---|
| `could not open the microphone` (CLI) or *Input not running* (desktop) | Windows: *Settings → Privacy & security → Microphone*: turn on *Microphone access* and *Let desktop apps access your microphone*. Check the device with `run.bat tuner --list-devices` and pick it with `--device N`. |
| The tuner shows `--` while you play | Input too quiet (status line level below about −60 dB): move closer, or choose another device. |
| Wrong octave on a very low note | Choose the right instrument: *piano* listens down to 26 Hz, *guitar* to 60 Hz. |
| First build fails while fetching ImGui/GLFW | It needs internet and Git once. Retry `build.bat`; or build without the GUI: `cmake -S . -B build\windows -A x64 -DMD_BUILD_DESKTOP_GUI=OFF`. |
| Desktop window does not open | It needs OpenGL 3.3 (any GPU from the last ten years; on a VM, enable 3D acceleration). |
| `dropped N samples` is not 0 | The PC was too busy for the analysis thread. Report it with the `--lines` output. |
