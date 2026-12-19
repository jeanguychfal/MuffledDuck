# Plan v1: Real-time Tuner & Live Spectrum

*Status: **implemented on 2026-12-19 from the first draft of this plan**, before this alignment was written:
the code uses Jetpack Compose and the libraries `dsp/ profiles/ audio/ engine/` (an `IAudioSource` interface),
not plain Views and `analysis/` + `AudioTap` as below. Section 0 lists these differences: keeping the code as
it is or migrating is still to be decided. Testing guides: `docs/TESTING_ON_PC.md`, `docs/ANDROID_SETUP.md`.
This alignment was made against `main` at `561c708`.
Background and reasons are in `music-app-brainstorm.md`. Where they differ, this plan wins.
Project rules still apply: [ARCHITECTURE.md](../ARCHITECTURE.md), [ENGINEERING.md](../ENGINEERING.md),
[PIPELINE.md](../PIPELINE.md).*

---

## 0. What changed when aligning with the repo

| Topic | First draft | Aligned with repo |
|-------|-------------|-------------------|
| Step 0 (CMake, tests, CI, WAV) | To do | **Mostly done.** Only test signals and recordings of real instruments ("golden files") remain |
| Folder layout | `core/ audio/ engine/` | Existing `core/ plugins/ io/ apps/ android/ tests/`, plus **one new library `analysis/`** |
| Audio abstraction | New `AudioSource` interface | Existing **`core::IAudioProcessor` + `ProcessorChain`**. Analysis gets its audio through an **`AudioTap`** processor |
| Android UI | Jetpack Compose, DataStore, Material navigation | **Plain Android Views built in code**, like the current app (no extra libraries). Compose stays an open question (§9) |
| Engine ownership | "App-level" | The engine **moves out of `MainActivity`** into the `Application` (a refactor of existing code) |
| Android work | Last step (risky setup) | **Early.** The NDK, Oboe, JNI and APK delivery already work, so each step can reach the phone |
| Desktop live host (miniaudio, ImGui) | Steps 2–3 | **Step 5, optional.** Not needed to reach the phone |
| Desktop OS, minimum Android version, CI | Open questions | **Answered by the repo:** Windows + Linux, `minSdk 26`, GitHub Actions |
| Kotlin `Note` enum | Not known | Stays for the piano. **The tuner's note names come from C++**, so there is one source of truth |

---

## 1. Goal and scope

**Goal:** the MuffledDuck Android app becomes a **toolbox**. It gains a **Tuner** and a **live Spectrum** fed by the microphone, for **guitar, tenor saxophone and piano**. All the signal processing (DSP) lives in portable, unit-tested C++, and the result reaches your phone through the existing pipeline.

| In scope (v1) | Out of scope (later / TBD) |
|---------------|----------------------------|
| `analysis/` library: FFT, pitch detection (YIN), note mapping, instrument profiles | Sax transcription (notes → MIDI/score) |
| CLI: pitch and spectrum of WAV files | Offline processing, ML models: **Python exploration TBD** |
| Android: tool shell (tabs), Tuner, Spectrum, Settings, existing Tone/piano screen kept as a tool | PC↔phone communication |
| Microphone input on Android (Oboe input stream, `RECORD_AUDIO`) | Score rendering, editing |
| Optional: desktop live tuner | iOS, Compose migration (unless chosen in §9) |

**Principle:** each step is one branch and one PR. **Merging a PR to `main` publishes a new APK**, so every step that touches Android lands on your phone.

---

## 2. What already exists (inventory)

| Area | Exists | Reused for |
|------|--------|-----------|
| `core::IAudioProcessor`, `ProcessorChain` | ✅ | `AudioTap` is a processor; chains stay the way audio is wired |
| `core::AudioBuffer` / `AudioBufferView` (planar float) | ✅ | Input of all analysis |
| `core::SineGenerator`, `Decibels`, `LinearSmoother` | ✅ | Test signals, dB conversion for the spectrum |
| `io::readWav` / `writeWav` (16/24-bit, float) | ✅ | CLI analysis, golden files |
| `apps/cli` (offline host, processes in blocks) | ✅ | Gains `--pitch` and `--spectrum` |
| `tests/support/SignalMath.hpp` (rms, peak) | ✅ | Grows with test-signal helpers |
| CI: GCC, Clang, MSVC, warnings as errors, CLI smoke test, APK build, release | ✅ | Every step |
| Android: Oboe **output** engine, JNI bridge, Kotlin `AudioEngine` interface + fake-friendly design | ✅ | Pattern copied for the **input** side |
| Android: piano screen, landscape = full screen, rotation without recreating the screen (`configChanges`) | ✅ | Becomes the **Tone** tool; same landscape idea for every tool |
| Kotlin unit tests of plain logic (`NoteTest`, `PianoLayoutTest`, `HeldNotesTest`) | ✅ | Same style for the shell, the tuner display and the session controller |
| Microphone input | ❌ | Listed as an open question in ARCHITECTURE.md; resolved in Step 2 |

---

## 3. Architecture

### 3.1 Layers (extends ARCHITECTURE.md)

```
        ┌──────────────────────────────┐  ┌───────────────────────────────────────┐
Hosts   │ apps/cli (offline, WAV)      │  │ android/ (Oboe in + out, real time)   │  later: apps/live (desktop)
        └──────────────┬───────────────┘  └──────────────────┬────────────────────┘
                       │                                     │
Plugins │ plugins/gain …                │ analysis/  ← NEW (muffledduck::analysis)
        │ (modify audio)                │ (turns audio into data: pitch, spectrum)
                       │                                     │
I/O     │ io/ (WAV; desktop only)
                       │
Core    │ core/  IAudioProcessor · ProcessorChain · AudioBuffer(View) · … · SpscFifo ← NEW
```

Dependencies still point **down only**. `analysis/` depends **only on `core`**, like plugins. It has no threads, no I/O and no platform code.

### 3.2 Why a separate `analysis/` library and not a plugin
- A plugin **changes** audio. An analyzer **reads** audio and produces **data** (readings, spectra). Keeping them apart keeps the meaning of `plugins/` clear (single responsibility).
- ENGINEERING.md already says optional abilities get **separate interfaces** (interface segregation). Analyzers are such an ability.
- The bridge between the two worlds is a single class, `AudioTap`, which **is** an `IAudioProcessor`. Hosts wire it into a chain like any other processor (Liskov substitution).

### 3.3 New building blocks

| Class | Module | Responsibility | Real-time thread? |
|-------|--------|----------------|-------------------|
| `SpscFifo` | core | Lock-free, single-producer/single-consumer sample queue, sized up front (no allocation after that) | Producer side: yes |
| `AudioTap` | analysis | `IAudioProcessor` that copies the incoming audio (mixed to mono) into a `SpscFifo` and **leaves the audio unchanged** | Yes (copy only) |
| `Window` | analysis | Hann / Hamming coefficients, applied to a frame | No |
| `Fft` | analysis | Your own radix-2 FFT, giving magnitude spectra; sized in `prepare` | No |
| `IPitchDetector` | analysis | Interface: samples → frequency + confidence. Lets you compare or swap algorithms | No |
| `YinPitchDetector` | analysis | YIN implementation of `IPitchDetector` | No |
| `NoteMapper` | analysis | Hz → MIDI note, name, octave, cents. Configurable A4 and transposition | No |
| `InstrumentProfile` | analysis | Guitar / tenor sax (B♭) / piano: range, window size, transposition, display hint | No |
| `PitchStabilizer` | analysis | Median filter + hysteresis so the displayed note doesn't flicker | No |
| `TunerAnalyzer` | analysis | Pulls from the FIFO, runs window + YIN + mapping + stabilizer, holds the **latest `TunerReading`** | No |
| `SpectrumAnalyzer` | analysis | Pulls from the FIFO, runs window + FFT + dB + log-frequency bins + peaks, holds the **latest `SpectrumFrame`** | No |

**Threads stay in hosts.** The analyzers expose an `update()` step that the host calls from its own analysis thread (Android) or loop (CLI). Tests call `update()` directly, so they are deterministic: no threads and no timing.

### 3.4 Data flow (Android)

```
 Oboe input callback (real-time) ──► ProcessorChain[ AudioTap ] ──► SpscFifo
                                                                       │
 Analysis thread (host, ~every 10 ms) ── TunerAnalyzer.update() ◄──────┤
                                     └─ SpectrumAnalyzer.update() ◄────┘ (only if a visible tool needs it)
                                                │ latest reading (mutex is OK: not the audio thread)
 UI thread (~30 Hz) ── JNI getTunerReading() / getSpectrum() ──► Tool views draw
```

The real-time rules in ARCHITECTURE.md apply to the input callback and `AudioTap::process()`: no allocation, locks, I/O, logging or exceptions. The analysis thread and the UI are **not** real-time, so a mutex between them is fine.

If one FIFO has two readers (tuner and spectrum), each analyzer gets **its own FIFO and tap**, both in the same chain. That keeps the FIFO a true single-consumer queue.

### 3.5 Domain facts (unchanged from the draft)
- **The analysis window must hold about 2 periods of the lowest note:**
  - guitar E2 (82 Hz): ≈ 2048 samples at 48 kHz,
  - tenor sax (concert A♭2, 104 Hz): ≈ 2048 samples,
  - piano A0 (27.5 Hz): 4096 samples or more.

  The window size is set **per profile**.
- **Tenor sax is a B♭ instrument:** written notes sound a major ninth lower. The display can show written or concert pitch.
- **An FFT peak is too coarse for tuning** (at 48 kHz, a 4096-point FFT has 11.7 Hz bins). **YIN gives the cents; the FFT is for the display.**
- **Piano is tuned slightly "stretched"** (its overtones run sharp). Piano mode only detects the note; it gives no tuning advice.
- **Cost of YIN on a phone:** the basic version takes about N²/2 operations per frame. For 4096 samples at 20 frames per second that's roughly 170 M operations per second. That's fine, but measure it. A faster FFT-based version is a later learning step.

---

## 4. Android app shell and UI (plain Views, no extra libraries)

### 4.1 Tools

| Tool | When | Content |
|------|------|---------|
| **Tone** | Step 2 (exists today) | Current test screen: tone, gain, piano keyboard |
| **Tuner** | Step 2 | Note, needle/cents, frequency, confidence. Landscape adds a pitch-over-time strip |
| **Spectrum** | Step 3 | Live spectrum (log frequency, dB), harmonics marked. Landscape: full screen, optional spectrogram |
| **Settings** | Step 4 | Instrument, A4, written/concert pitch |
| Recorder, Analyzer, Transcriber… | later | Plug into the same shell |

### 4.2 Shell rules
- **`Tool` interface (Kotlin):** id, title, icon, `createView(context)`, `onOrientationChanged(landscape)`, `onShown()` / `onHidden()`, and **`needs`**, the audio it requires (tone output, mic pitch, mic spectrum).
- **`ToolRegistry`:** a list of tools. The shell builds its navigation from it. Adding a tool means one new class and one list entry (open/closed principle).
- **Navigation built in code**, like the current layout:
  - **portrait:** a tab bar at the bottom,
  - **landscape:** a narrow icon column on the side.
  
  Where it goes is a **pure Kotlin function**, unit tested like `PianoLayout`.
- **Portrait = setup, landscape = see more:**
  - **portrait** shows the settings inline,
  - **landscape** hides them behind a ⚙ button and hides the system bars, reusing the existing full-screen code.
- **Rotation** keeps using the existing `configChanges` (the screen isn't recreated). The audio doesn't depend on it anyway (see 4.3).
- Past about 5 tools, the bar switches to a "More" entry.

### 4.3 Engines: owned by the app, not by a screen
- Today `MainActivity` creates the engine. That moves to a new **`MuffledDuckApp : Application`**, which owns:
  - the existing **output engine** (Tone tool),
  - a new **input engine** (`android::CaptureEngine` in C++, with `AudioInput` / `NativeAudioInput` in Kotlin, following the same pattern as `AudioEngine` / `NativeAudioEngine`).
- **`AudioSessionController`** (pure Kotlin, unit tested) decides which streams run:
  - **inputs:** app in foreground? microphone permission granted? the visible tool's `needs`;
  - **output:** start/stop calls on the engine interfaces, so tests use fakes.
- `MainActivity` only **forwards** `onStart`/`onStop` as "foreground" signals. The app has a single activity, so these match the app's foreground state. (`ProcessLifecycleOwner` would add an AndroidX dependency; it isn't needed.)
- Each engine has one job (single responsibility): the output engine connects Oboe output to a chain; the capture engine connects Oboe input to a chain of taps.

### 4.4 Settings storage
A **`SettingsStore` interface** backed by `SharedPreferences`, which is part of Android (no extra library). It holds the instrument, A4 and written/concert choice. All tools read from it. Tests use an in-memory fake.

### 4.5 Microphone permission
- Add `RECORD_AUDIO` to the manifest and request it at runtime the first time a tool needs the mic.
- If it's denied, the Tuner and Spectrum show a "microphone needed" message with a retry button. The Tone tool keeps working.

---

## 5. Milestones (one branch + PR each; merge = APK on your phone)

### Step 0: Remaining setup (small PR, can join Step 1)
- **Already done:** CMake + presets, GoogleTest, CI (3 compilers + APK + release), WAV I/O, `SineGenerator`, `SignalMath`.
- **To do:**
  - `tests/support/TestSignals.hpp`: sine with harmonics, detuned sine, white noise with a fixed seed, silence, frequency sweep.
  - `tests/data/` for **golden recordings**: one guitar string, one sax note, one piano key, as short mono WAVs. `*.wav` is currently in `.gitignore`, so add an exception for `tests/data/`.
- **Done when:** helpers are tested and the golden files are in the repo.

### Step 1: `analysis/` library + CLI pitch
- **Delivers:** `muffledduck-cli --pitch guitar_E.wav` prints `E2  82.1 Hz  -3 cents` (per frame or a summary). It's tested in CI on all three compilers.
- **Tasks:**
  - `core::SpscFifo`, `analysis::AudioTap`, `Window`, `IPitchDetector` + `YinPitchDetector`, `NoteMapper`, `PitchStabilizer`, `TunerAnalyzer`.
  - New CMake target `muffledduck::analysis`. Add it to the Android CMake now so the Android build already compiles it.
  - CLI `--pitch` option, plus a line in the CI smoke test: generate `--tone 440`, check that `--pitch` says A4.
- **Tests (in `tests/analysis/`, `tests/core/`):**
  - **`SpscFifo`:** wrap-around, full and empty, a 2-thread stress test.
  - **`AudioTap`:** audio passes through unchanged; samples arrive in the FIFO.
  - **YIN:**
    - a 440 Hz sine gives A4 within ±1 cent,
    - a +7 cent detune is read within ±1 cent,
    - a harmonic-rich signal gives the right octave,
    - noise and silence give low confidence,
    - edge notes E2 and C8.
  - **`NoteMapper`:**
    - A4 = 440 vs 442,
    - sharp/flat names,
    - octave boundaries (B3 → C4).
  - **Stabilizer:** a single outlier doesn't change the note; a held new note does after the hysteresis delay.
  - **Golden files:** each gives the expected note.
- **Done when:** CI is green and the CLI reads your guitar, sax and piano recordings correctly.
- **Learn:** autocorrelation, YIN, cents (`1200·log2(f/f_ref)`), octave errors, lock-free queues.

### Step 2: Android tool shell + live Tuner on the phone
- **Delivers:** an APK with tabs **Tone · Tuner**. The Tuner shows the live note and cents from the mic on your Galaxy A17.
- **Tasks:**
  - `MuffledDuckApp` owns the engines; move engine creation out of `MainActivity`.
  - `AudioSessionController`, `Tool`, `ToolRegistry`, shell layout (bar or column by orientation).
  - The current screen becomes `ToneTool`, with its behavior unchanged.
  - C++ `CaptureEngine`:
    - Oboe input stream, float, mono, low-latency, 48 kHz,
    - chain `[AudioTap]`,
    - analysis thread calling `TunerAnalyzer::update()`.
  - JNI: start/stop input, get the latest reading. Kotlin `AudioInput` interface + `NativeAudioInput`.
  - `TunerTool` view: needle drawn on a Canvas like `PianoView`; landscape adds the pitch history strip.
  - `RECORD_AUDIO` in the manifest + runtime request + denied state.
  - Update ARCHITECTURE.md: new `analysis/` layer, microphone input no longer an open question.
- **Tests (JUnit, off-device, the current repo style):**
  - **`AudioSessionController`:** the right streams for each tool, foreground, background and permission state, using fake engines.
  - **`ToolRegistry`:** order and uniqueness.
  - **Shell layout function:** portrait gives a bottom bar, landscape a side column.
  - **Tuner display maths:** cents to needle angle, clamping, colour zones.
  - **Architecture check:** nothing in `analysis/` or the engines depends on UI classes, so rotation or a tab switch can't affect the audio.
  - **Manual checklist on the phone:**
    - each tab works,
    - rotation while playing,
    - permission denied, then granted,
    - app in background and back,
    - headphones plugged in or out.
- **Done when:** you tune your guitar with the phone, and the Tone tool still works.
- **Learn:** Oboe input, the Android app lifecycle, permissions, JNI with a worker thread.

### Step 3: Spectrum (CLI + phone)
- **Delivers:**
  - `muffledduck-cli --spectrum file.wav --csv out.csv`,
  - a **Spectrum** tab on the phone (live, log frequency, dB, harmonics marked; landscape full screen, optional scrolling spectrogram).
- **Tasks:**
  - Your own radix-2 `Fft`, `Window` functions, `SpectrumAnalyzer` (dB via `core::Decibels`, log bins, peak picking).
  - A second tap and FIFO in the capture chain. It runs **only while the Spectrum tool is visible** (its `needs`).
  - `SpectrumView` drawn on a Canvas.
- **Tests:**
  - **FFT vs a naive DFT written in the test** (reference with no extra library), within tolerance.
  - A sine at a bin's exact center gives a peak in that bin.
  - Parseval's theorem (signal energy is the same before and after the FFT).
  - Window coefficients.
  - Log-bin mapping.
  - Peak picking finds the harmonics of a synthetic tone.
  - **On Android, JUnit:** the spectrum to pixels mapping.
- **Done when:** you see the different harmonic profiles of guitar, sax and piano on the phone.
- **Learn:** DFT/FFT, spectral leakage, windows, the trade-off between time and frequency resolution.

### Step 4: Instrument profiles + Settings tool
- **Delivers:** a **Settings** tab (instrument, A4 between 430 and 450 Hz, written/concert pitch for sax). The Tuner adapts: guitar shows the nearest open string, sax shows written or concert pitch, piano only detects the note.
- **Tasks:**
  - `InstrumentProfile` data (C++, the single source of truth) exposed through JNI.
  - `SettingsStore` (SharedPreferences).
  - Profile → analyzer window size and detection range.
- **Tests:**
  - Tenor sax: written D5 equals concert C4.
  - Changing A4 shifts the cents.
  - Each profile's window covers its lowest note.
  - Guitar string matching.
  - `SettingsStore` round trip, with a fake in JUnit.
- **Done when:** a sax player reads written pitch, and guitar mode guides tuning string by string.

### Step 5 (optional): Desktop live tuner
- **Delivers:** `apps/live` (`muffledduck-live`), a live terminal tuner on Windows or Linux. Optionally an ImGui window with the spectrum.
- **Tasks:**
  - Vendor **miniaudio** (single header) under `third_party/`, so cloud builds don't need GitHub downloads.
  - Desktop capture → the same `AudioTap` → the same analyzers.
  - The CI builds it; you test it by ear on your PC.
- **Why optional:** the phone already has the tuner. This is mostly the start of the **PC side** for the future offline work.

### Mapping to the steps you approved earlier

| Approved step | Now |
|---------------|-----|
| 1 CLI pitch on WAV | **Step 1** (same) |
| 2 Live tuner, desktop terminal | **Step 2 on the phone** (desktop version → Step 5) |
| 3 Live spectrum, desktop GUI | **Step 3**, CLI + phone (desktop GUI → Step 5) |
| 4 Instrument profiles | **Step 4** (same) |
| 5 Android app | Spread over Steps 2–4: the Android setup already works |

---

## 6. Workflow per step (from PIPELINE.md and CLAUDE.md)

1. Branch `claude/<topic>` from `main`.
2. Build and test in the cloud: `cmake --preset dev && cmake --build --preset dev && ctest --preset dev`.
3. Push. CI runs the 3 compilers and the APK build. The APK is downloadable from the run's artifacts to test before merging.
4. PR into `main` once CI is green. **Merging publishes the release APK to your phone.**
5. Follow the C++ coding standard: `m_` members, no `auto` for simple types, braces everywhere, `muffledduck::analysis` namespace, headers in `include/muffledduck/analysis/`.

---

## 7. Risks and mitigations

| Risk | Mitigation |
|------|-----------|
| Octave errors (sax, piano) | YIN threshold tuning, harmonic-rich test signals, golden files |
| Readings jump around | `PitchStabilizer` (median + hysteresis), confidence threshold |
| Slow detection for low piano notes | Window size per profile; accept slower response in the lowest octave |
| Galaxy A17 input quirks (sample rate, low-latency input availability) | Log the actual stream settings (as the output engine does); `ProcessSpec` takes the real rate |
| YIN too costly on the phone at 4096 samples | Measure; lower the analysis rate; FFT-based YIN later |
| Moving the engine out of `MainActivity` breaks the Tone tool | Do it first in Step 2, with JUnit tests on `AudioSessionController` and a manual check of the Tone tool |
| Microphone permission denied | Explicit denied state; the Tone tool still works |
| Too many tools for the bottom bar | Registry-based navigation; "More" entry past about 5 tools |
| Cloud sessions can't download from GitHub archives | Vendor single-header libraries (miniaudio) instead of FetchContent; GoogleTest is already handled |

---

## 8. Deferred

- **Offline processing exploration (TBD):** Python + Demucs (separation), basic-pitch (transcription), music21 (notation). Possibly a separate sandbox exchanging WAV/MIDI/MusicXML files with the C++ project. Later options: ONNX Runtime in C++, or a Python process on the PC.
- **Sax transcription:** reuses `YinPitchDetector`, `NoteMapper` and `InstrumentProfile`, plus note-start (onset) detection.
- **PC↔phone communication.**
- **Score editor:** a separate project.
- **Android emulator tests in CI:** already listed in PIPELINE.md's "next steps".

---

## 9. Open questions

1. **Android UI toolkit:** stay with **plain Views built in code** (the current choice, no libraries; the recommendation for v1) or move to **Jetpack Compose** (modern, adaptive navigation built in, but adds libraries and means rewriting the current screen)?
2. **Order:** OK with bringing Android forward (Steps 2–4 deliver to the phone), and making the desktop live host optional (Step 5)?
3. **Write the FFT and YIN yourself:** assumed yes (learning), tested against a naive DFT and synthetic signals. Confirm?
4. **Golden recordings:** you record short WAVs of one guitar string, one sax note and one piano key (any recorder app; mono, 48 kHz if possible).
