# Plan v1: Real-time Tuner & Live Spectrum (Android target)

*Status: implemented (steps 0 to 5), 2026-12-19. How to test it: `docs/TESTING_ON_PC.md` and `docs/ANDROID_SETUP.md`. Background and reasons are in `music-app-brainstorm.md`.*

---

## 1. Goal and scope

**Goal:** an **Android app** that shows, live from the microphone:
- the **note** being played and **how many cents sharp or flat** it is (the tuner),
- a **live frequency spectrum**,

for **guitar, tenor saxophone and piano**. It is built on a **C++ core** where every block has **unit tests**.

| In scope (v1) | Out of scope (later / TBD) |
|---------------|----------------------------|
| WAV file analysis from the command line | Sax transcription (notes → MIDI/score) |
| Live tuner (desktop terminal, then Android) | Offline processing: separation, chords, ML models; **Python exploration TBD** |
| Live spectrum (desktop GUI, then Android) | PC↔phone communication |
| Instrument profiles (guitar, tenor sax B♭, piano) and an A4 setting | Score rendering, editing |
| Unit tests for every block | iOS |

**Principle:** every step produces something you can **use or demo**.

---

## 2. Technology decisions

| Area | Choice | Why |
|------|--------|-----|
| Language | **C++17 or C++20** | Native speed, real-time safe, runs on Android through the NDK |
| Build | **CMake** | The same files build for desktop and the Android NDK |
| Unit tests | **GoogleTest** (or Catch2) + `ctest` | Standard; runs on the desktop for the whole platform-independent core |
| FFT | **Write a radix-2 FFT yourself**, checked against **pocketfft/KissFFT** in tests | Learning, with a trusted reference to compare against |
| Pitch detection | **Write YIN yourself** | Learning; accurate to within a few cents |
| Desktop audio | **miniaudio** | Single header, cross-platform, simple |
| Android audio | **Oboe** (Google's library, which uses AAudio or OpenSL ES underneath) | Google's recommended low-latency path, well documented |
| Desktop GUI (step 3) | **Dear ImGui + ImPlot** | Light, ideal for live plots and debugging. It stays a **developer tool** |
| Android UI | **Kotlin + Jetpack Compose**, calling the C++ core through a thin **JNI** bridge | Standard Android stack, clean split between UI and core |
| Development device | A real Android phone over USB (adb) | **The emulator's microphone is unreliable for audio testing** |

Because audio input sits behind one interface (`AudioSource`), using **miniaudio on desktop and Oboe on Android** is just two small adapters. That's a good demonstration that the design is decoupled.

---

## 3. Architecture

```
┌────────────────────────────────────────────────────────────┐
│ Front ends: CLI · Desktop (ImGui) · Android (Compose)      │
└───────────────▲────────────────────────────────────────────┘
                │ read-only results: TunerReading, Spectrum
┌───────────────┴────────────────────────────────────────────┐
│ Engine (glue): owns threads, ring buffer, analysis loop    │
└───────────────▲────────────────────────────────────────────┘
                │ AudioSource interface
┌───────────────┴────────────────────────────────────────────┐
│ Adapters: miniaudio mic · Oboe mic · WAV file · Synthetic  │
└────────────────────────────────────────────────────────────┘

        core DSP library (pure, no I/O, no threads, no UI)
        ├─ fft         → magnitude spectrum
        ├─ window      → Hann/Hamming, framing
        ├─ pitch_yin   → frequency + confidence
        ├─ note_map    → note, octave, cents (with instrument profile)
        ├─ smoothing   → stabilizes the displayed reading
        └─ profiles    → guitar / tenor sax (B♭) / piano settings
```

### Components and their responsibilities

| Component | Responsibility | Depends on |
|-----------|----------------|------------|
| `core/dsp` | FFT, windows, YIN, note mapping, smoothing. Pure functions or classes working on sample buffers | Nothing (only the standard library) |
| `core/profiles` | For each instrument: lowest and highest notes, analysis window size, transposition (B♭ for tenor sax), default display | Nothing |
| `audio/` | The `AudioSource` interface and its adapters: WAV file, synthetic generator, miniaudio, Oboe | Third-party audio libraries |
| `engine/` | Lock-free ring buffer, the analysis loop, and publishing the latest results to the UI thread-safely | core, the `AudioSource` interface |
| `apps/cli` | The `pitch` and `tuner` commands | engine, audio |
| `apps/desktop` | ImGui window with the live spectrum and tuner | engine, audio |
| `android/` | Kotlin app, JNI bridge, Oboe adapter | engine (compiled with the NDK) |
| `tests/` | Unit tests and golden audio files | everything except the UIs |

### Real-time rules
- The audio callback **only copies samples** into the ring buffer: no memory allocation, no locks, no logging.
- All analysis runs on a separate thread. The UI only **reads the latest result**.
- Window size depends on the instrument profile, which is the trade-off between delay and the lowest detectable note:
  - guitar: about 2048 samples at 48 kHz,
  - tenor sax: about 2048 samples,
  - piano: 4096 samples or more for the lowest octave.

### Proposed repository layout
```
/core        dsp/, profiles/
/audio       source interface + adapters (wav, synth, miniaudio, oboe)
/engine      ring buffer, analysis loop
/apps        cli/, desktop/
/android     Gradle project (Kotlin + JNI + Oboe)
/tests       unit/, golden/ (short real recordings)
/docs        this plan, brainstorm, notes
```

---

## 4. App shell and UI (several tools in one app)

The app is a **toolbox**: one app, several **tools** (modules) you switch between. v1 ships two tools plus settings. Later tools plug in without changing the existing ones.

### 4.1 Tools

| Tool | v1? | Content |
|------|-----|---------|
| **Tuner** | ✅ | Note, needle/cents, frequency, instrument hint (guitar string, sax written/concert) |
| **Spectrum** | ✅ | Live spectrum (log frequency, dB), harmonics marked, optional scrolling spectrogram |
| **Settings** | ✅ | Global: instrument profile, A4, written/concert pitch, theme |
| Recorder | later | Record and save WAV (input for the offline track) |
| Analyzer | later | Open a file: waveform, spectrogram, pitch track |
| Sax transcriber / Score | later | Notes → MIDI → score |

### 4.2 Navigation pattern (adapts to orientation)

| Orientation | Navigation | Why |
|-------------|-----------|-----|
| **Portrait** | **Bottom navigation bar** (Tuner · Spectrum · Settings) | Standard on phones, reachable with the thumb |
| **Landscape** | **Navigation rail** (a slim column of icons on the side) | Leaves the full height for the visual |

On Android, Material 3's `NavigationSuiteScaffold` switches between the bottom bar and the rail **automatically** based on window size. With more than about 5 tools later, move to a drawer or a "More" entry.

### 4.3 Orientation rule: portrait = setup, landscape = see more

| | **Portrait** | **Landscape** |
|---|---|---|
| Purpose | Use + configure | **Watch**: maximum visualization |
| Settings controls | Visible inline (instrument chips, A4) | **Hidden**: a single ⚙ icon opens a bottom sheet or side panel |
| Tuner | Large note + needle, settings below | Note + needle **plus a pitch-over-time strip** (the extra width shows history) |
| Spectrum | Spectrum plot, controls below | **Full-screen spectrum**, optional spectrogram underneath, small overlay with the tuner reading |

Wireframes:

```
PORTRAIT — Tuner                LANDSCAPE — Tuner
┌─────────────────┐             ┌──┬──────────────────────────────┐
│      A4         │             │🎵│   A4  +3¢   ──────|──         │
│   ───|─────     │             │📈│  pitch over time:            │
│     +3 ¢        │             │⚙ │  ~~~~~~^~~~~~~~~~~~~~~~~~~~  │
│   440.8 Hz      │             └──┴──────────────────────────────┘
│ [Guitar][Sax][Piano]│
│ A4 = 440 Hz  ▾  │             LANDSCAPE — Spectrum
├─────────────────┤             ┌──┬──────────────────────────────┐
│ 🎵  📈  ⚙       │             │🎵│ ▁▂█▃▁▆▂▁▄▁▂▁▁  (A4 +3¢ overlay)│
└─────────────────┘             │📈│ spectrogram ░░▒▒▓▓░░▒▒       │
                                │⚙ │                          [⚙] │
                                └──┴──────────────────────────────┘
```

### 4.4 Rules that keep the UI decoupled

- **Each tool is a self-contained UI module**, described by: an id, a title, an icon, a **portrait layout**, a **landscape layout**, and the **engine results it needs** (tuner reading, spectrum, both).
- **A tool registry:** the app shell builds its navigation from the list of registered tools. Adding a tool means adding a module and one registry entry.
- **Screens never own resources.** The audio engine (microphone, threads, analysis) is created **once at app level**, outside the UI. A screen only **reads** results and **sends commands**. So rotating (which on Android destroys and rebuilds the screens) or switching tabs has no effect on the audio. That follows from the decoupling; it doesn't need special handling.
- **Who starts and stops the microphone:** the app lifecycle, not a screen. The mic runs while the app is in the foreground, the permission is granted, and at least one open tool needs audio. On Android, the foreground/background signal comes from `ProcessLifecycleOwner` (app-wide), not from a screen.
- **Compute only what is visible:** the engine runs pitch detection always (it's cheap). The FFT for the spectrum runs only while a tool that needs it is on screen. Tools *subscribe* to results.
- **Shared settings** (instrument, A4, written/concert) live in one settings store (DataStore). Every tool reads from it, so changing the instrument in Settings updates the Tuner too.
- **Layout picks from window size, not "is it a phone"**: use `WindowSizeClass` (compact/medium/expanded). This also covers split-screen and tablets.
- The UI layer contains **no DSP**. It only displays readings and sends commands (start/stop, set profile).

### 4.5 Desktop (developer tool)
The ImGui app mirrors the same idea with a **tab bar** (Tuner · Spectrum · Settings). The window is resizable, so it lets you try "narrow vs wide" layouts early, before Android.

---

## 5. Milestones

Each step lists what it **delivers**, its **tasks**, its **tests**, when it's **done**, and what you'll **learn**.

### Step 0: Setup (prerequisite)
- **Delivers:** a repository that builds and runs tests.
- **Tasks:** CMake structure, GoogleTest, a **synthetic signal generator** (sine, sine + harmonics, noise, silence, detuned sine), a WAV reader (write it yourself or use a small library such as dr_wav).
- **Tests:** the generator produces the expected values and length; a WAV file survives a write-then-read round trip.
- **Done when:** `cmake --build` and `ctest` pass, with tests running automatically (GitHub Actions recommended).
- **Learn:** CMake, test setup, how digital audio is stored (sample rate, PCM formats).

### Step 1: Command-line pitch tool on WAV files
- **Delivers:** `pitch file.wav` prints `E2  82.1 Hz  -3 cents`, either once for the whole file or per frame.
- **Tasks:** framing and windowing, **YIN**, the **note mapping** (Hz to note, octave and cents, with configurable A4), a simple median filter to smooth the result.
- **Tests:**
  - A pure sine at 440 Hz gives A4, within ±1 cent.
  - A sine detuned by +7 cents gives A4 +7, within ±1 cent.
  - A harmonic-rich signal gives the right fundamental (no jump to the wrong octave).
  - Noise or silence gives "no pitch" (low confidence).
  - Edge notes: guitar E2 (82 Hz), piano C8 (4186 Hz).
  - **Golden files:** one guitar string, one sax note, one piano key, each recorded by you.
- **Done when:** your own recordings of guitar, sax and piano give the right note.
- **Learn:** periodicity and autocorrelation, YIN, the math behind cents (`1200·log2(f/f_ref)`), octave errors.

### Step 2: Live tuner in the terminal (desktop microphone)
- **Delivers:** a live terminal display such as `A4  ▏····|··▕  +3¢`, refreshed about 20 times a second.
- **Tasks:** the `AudioSource` interface, the miniaudio adapter, the **lock-free single-producer/single-consumer ring buffer**, the analysis thread, a stable reading (hysteresis on note changes).
- **Tests:**
  - Ring buffer: wrap-around, overrun and underrun behavior, and a stress test with two threads.
  - The whole engine fed by the **synthetic source** (no hardware) gives the expected readings.
- **Done when:** you can tune your guitar and sax from the terminal.
- **Learn:** audio callbacks, threads, lock-free structures, latency, buffer sizes.

### Step 3: Live spectrum (desktop GUI)
- **Delivers:** an ImGui window with a **tab bar (Tuner · Spectrum · Settings)**, a live spectrum plot (log frequency axis, dB scale), the fundamental and harmonics marked, and the tuner reading.
- **Tasks:** your own **FFT**, windowing, conversion of magnitudes to dB, a log-frequency display, peak picking, optionally a scrolling spectrogram. Tabs share one engine; the FFT runs only while the Spectrum tab is open.
- **Tests:**
  - Your FFT matches pocketfft/KissFFT within a small tolerance.
  - A sine at a bin's exact center gives a peak in the right bin.
  - Parseval's theorem holds (the signal's energy is the same before and after the FFT).
  - The window functions have the expected values.
- **Done when:** you can see the different harmonic profiles of guitar, sax and piano live.
- **Learn:** the DFT and FFT, spectral leakage, windows, the trade-off between time and frequency resolution.

### Step 4: Instrument profiles and settings
- **Delivers:** an instrument selector (guitar / tenor sax / piano), an **A4 setting** (e.g. 438–445 Hz), and **written or concert pitch** display for tenor sax.
- **Tasks:**
  - Profile data: frequency range, window size, transposition.
  - Guitar mode: show the nearest open string (E A D G B E).
  - Piano mode: detection only (no tuning advice, because of stretch tuning).
- **Tests:**
  - Tenor sax: written D5 equals concert C4 (a major ninth apart).
  - Changing A4 shifts the cents as expected.
  - Each profile's window covers its lowest note.
  - Guitar string matching.
- **Done when:** a sax player can read written pitch, and the guitar mode guides tuning string by string.
- **Learn:** transposing instruments, how the analysis settings depend on the instrument.

### Step 5: Android app
- **Delivers:** an installed Android app with the tuner, the spectrum and instrument selection, tested on your phone.
- **Tasks:**
  - Android project (Gradle, NDK, CMake integration) that reuses the same `core` and `engine`.
  - **Oboe adapter** (low-latency mode, input stream, 48 kHz).
  - **JNI bridge** (start/stop, set profile, read the latest readings).
  - **App shell** (section 4): tool registry, `NavigationSuiteScaffold` (bottom bar in portrait, rail in landscape), Tuner / Spectrum / Settings tools.
  - A **portrait and a landscape layout** for each tool, chosen with `WindowSizeClass`. In landscape, settings go behind a ⚙ sheet.
  - **App-level engine:** the microphone keeps running across tab switches and rotation. Tools subscribe to the results they need.
  - Settings store (DataStore) shared by all tools.
  - Compose drawing: tuner needle, pitch-over-time strip, spectrum on a Canvas.
  - **Microphone permission** (`RECORD_AUDIO`, requested at runtime).
  - Handle the app going to the background and back (pause and resume the audio stream).
- **Tests:**
  - All core and engine tests still pass when built for Android (optionally run them on the device).
  - JNI bridge: a small instrumented test.
  - **UI tests in both orientations:** Compose UI tests for navigation (each tab opens its tool) and the layout choice (portrait shows inline settings, landscape hides them).
  - **Screenshot tests** (Roborazzi or Paparazzi) for each tool × portrait/landscape, to catch layout regressions.
  - Architecture check: the engine has no dependency on any UI class, and rebuilding the UI (rotation, tab switch) leaves the audio stream untouched.
  - A manual checklist on the phone: each instrument, permission denied, rotating the screen while playing, switching tabs while playing, background/foreground.
- **Done when:** on your phone you can switch between Tuner, Spectrum and Settings, rotate the phone at any time without a gap in the audio, and get correct readings for guitar, sax and piano.
- **Learn:** the Android NDK, JNI, Oboe/AAudio, the Android app lifecycle, Compose, adaptive layouts.

---

## 6. Risks and mitigations

| Risk | Mitigation |
|------|-----------|
| Octave errors (reading the wrong octave), especially on sax and piano | YIN threshold tuning, harmonic-rich test signals, golden files |
| Readings jump around | Median filter, hysteresis, confidence threshold |
| Detection too slow for low piano notes | Window size per profile; accept that the lowest octave is slower |
| Android audio quirks (sample rate, latency, device differences) | Oboe; test on a real device; log the actual stream settings |
| The real-time thread blocks (glitches) | Strict callback rules; a debug check that the callback never allocates |
| The number of tools outgrows the bottom bar | Registry-based navigation; switch to a drawer or a "More" entry past about 5 tools |
| JNI/Gradle/NDK setup takes a lot of time | Do it last (step 5). Keep the core finished and tested on desktop first |

---

## 7. Deferred (to plan later)

- **Offline processing exploration (TBD):** Python + Demucs (separation), basic-pitch (transcription), music21 (notation). As a learning track it can be a **separate Python sandbox** that exchanges plain files (WAV/MIDI/MusicXML) with the C++ project. Later options: ONNX Runtime in C++, or a Python process on the PC.
- **Sax transcription:** pitch + note-start detection → MIDI → MusicXML. It reuses most of the step 1 to 4 code.
- **PC↔phone communication.**
- **Score editor:** a separate project.

---

## 8. Open questions for this plan

1. **Desktop development OS:** Linux, Windows or macOS? This affects toolchain setup.
2. **Minimum Android version:** AAudio needs Android 8.0 (API 26) or later. Oboe falls back automatically on older versions. Suggestion: `minSdk 26`.
3. **Write the FFT/YIN yourself:** confirmed as the learning path? (They're tested against libraries either way.)
4. **CI:** GitHub Actions running the desktop tests on every push?
