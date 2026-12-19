# Audio → Stems → Score: Brainstorm (v2)

*Status: brainstorm only, no code yet. v1 2026-12-19; v2 adds your decisions from the same day.*

> **Note:** this is the early brainstorm, written before reading the repository. Where it differs from `plan-v1-realtime.md` (folder layout, UI toolkit, step order), the plan wins.

---

## 0. Decisions so far

| Topic | Decision |
|-------|----------|
| Goal | **Learning project**, but every step must deliver something usable |
| Current focus | **Real-time part: tuner and live spectrum.** The offline part (separation, transcription) comes later |
| Instruments | **Guitar, tenor saxophone, piano** |
| Score target | Full notation for **one instrument, ideally saxophone** |
| Platforms | **Mobile** for real-time. **PC** for heavy work. Maybe a PC↔phone link later (TBD) |
| Language | **C++** |
| Distribution | Personal use only (so YouTube import and licenses are not a concern) |
| Editing | A separate future project, not planned yet |
| Quality rule | **Every block has unit tests** |
| Mobile OS | **Android** (testing on a real device) |
| Scope of v1 | Steps 1–5 (tuner and spectrum, desktop then Android). **Sax transcription deferred.** See `plan-v1-realtime.md` |
| Offline processing | Learning track, **Python exploration TBD** |

---

## 1. The idea in one sentence

Take **any sound** (recording, file, mic), **split it into instruments**, and **turn each one into a score**. The first deliverable is the **real-time tuner and live spectrum**.

---

## 2. Building blocks

| # | Block | Input → Output | Phase |
|---|-------|----------------|-------|
| A | **Audio I/O** | file / mic → `AudioBuffer` | **Real-time (now)** |
| D1 | **Spectrum** | `AudioBuffer` → magnitude spectrum (FFT) | **Real-time (now)** |
| D2 | **Pitch detection** | `AudioBuffer` → frequency + confidence | **Real-time (now)** |
| D3 | **Note mapping** | frequency → note, octave, cents off (with instrument transposition) | **Real-time (now)** |
| J | **Visualize** | spectrum / pitch → UI | **Real-time (now)** |
| D4 | **Onset detection** | `AudioBuffer` → note start times | Bridge |
| E | **Transcribe** | audio → `NoteEvents` (MIDI) | Offline |
| C | **Separate** | mix → stems | Offline |
| F | **Notate** | `NoteEvents` → MusicXML | Offline |
| G | **Render** | MusicXML → SVG/PDF | Offline |
| H | **Edit** | MusicXML → MusicXML | Separate project |

### Data contracts
```
AudioBuffer → float32 samples + sample rate (in memory) / WAV (on disk)
NoteEvents  → MIDI
Score       → MusicXML
```

---

## 3. Which real-time blocks will the offline part reuse?

**Almost all of them.** This is the strongest argument for starting with real-time.

| Real-time block | Reused offline by | How |
|-----------------|-------------------|-----|
| **A Audio I/O** (file reading, buffers, resampling) | Everything | The same `AudioBuffer` type and WAV reader feed the whole pipeline |
| **D1 Spectrum / FFT** | Transcription, onset detection, spectrogram view | A spectrogram is just a sequence of FFT frames |
| **D2 Pitch detection** | **Sax transcription** | See the insight below |
| **D3 Note mapping** (Hz → note, transposition) | Notation | The same code places notes on the staff, including B♭ transposition |
| **J Spectrum/pitch display** | Multitrack view | Same rendering, run over a file instead of live |
| **Test signal generator** (sines, harmonics, noise) | Testing every block | Shared test infrastructure |

### Insight: the saxophone path is short
The **tenor saxophone plays one note at a time.** So:

> **Pitch tracker (from the tuner) + onset detection = a saxophone transcriber.**

If you record **yourself playing solo sax**, you don't need **separation** (block C) or a machine-learning model at all. Turning audio into a score then becomes:

```
mic/WAV → pitch track (D2) + onsets (D4) → note segmentation → NoteEvents → notation (F) → MusicXML
```

So your score goal ("sax, full notation") follows directly from the tuner work. Separation is only needed later, to pull a sax out of a full band recording.

Guitar and piano can play several notes at once (chords). They'll need a machine-learning model later; that's the offline phase.

---

## 4. C++: any blockers?

### Real-time part: **no blockers. C++ is the best choice here.**
Real-time audio means low, predictable delay and no garbage-collection pauses. That's exactly what C++ is good at, and it's what professional audio software uses. Python is not suitable for real-time audio callbacks.

Useful libraries:

| Need | Options | Note |
|------|---------|------|
| Audio I/O, cross-platform incl. mobile | **miniaudio** (single header, Windows/macOS/Linux/Android/iOS), Oboe (Android), RtAudio/PortAudio (desktop only) | miniaudio fits "small decoupled adapter" well |
| Full framework (audio + UI + mobile) | **JUCE** | Very complete. Free for personal use under its GPL or personal license. Ties you to its UI style |
| FFT | **pocketfft**, PFFFT, KissFFT (permissive licenses); FFTW (GPL, fastest) | Start with KissFFT or pocketfft. Or write your own radix-2 FFT for learning, and test it against the library |
| Pitch detection | **Write YIN yourself** (good for learning). Use aubio (C, GPL) as a reference to compare against | |
| Unit tests | **GoogleTest** or **Catch2** | |
| Build | **CMake** | Works for desktop, the Android NDK and iOS |

### Offline part: **one soft blocker (the ML models), with workarounds**
The separation and transcription models (Demucs, basic-pitch) are built in Python with PyTorch or TensorFlow. Options:
1. **Run them as a Python process on the PC**, behind the file-format boundary (WAV in, WAV/MIDI out). The C++ app doesn't care what produced the files. This fits "PC does the heavy work" well.
2. **Run them in C++** through **ONNX Runtime** (basic-pitch can be exported to ONNX). There are also community C++ ports such as `demucs.cpp`.
3. **Notation (F)** has no C++ library like Python's music21. You would write it yourself, which is a good learning area, or keep it in Python.

**Conclusion:** use C++ for the core and real-time. Python is allowed only as an optional, replaceable adapter for the ML models in the offline phase.

### C++ on mobile: the real decision is the **UI**
The DSP core is plain C++ and compiles anywhere. The open question is how to put a UI on top:

| Option | Pros | Cons |
|--------|------|------|
| **JUCE** (C++ UI everywhere) | One codebase, audio and UI together | Its UI style; the core and the UI can get mixed if you're not disciplined |
| **Native UI** (Kotlin on Android, Swift on iOS) + C++ core | Most native feel, clean separation | Two UIs, plus JNI / Objective-C++ bridges |
| **Flutter** + C++ core via FFI | One UI for both platforms, keeps the core decoupled | Learning Dart; FFI bridge code |
| **Qt/QML** | C++ throughout, mobile supported | Heavy; licensing |

**Recommendation:** start **on desktop** (fastest to iterate and debug) with a **pure C++ core library with no UI dependency**. Choose the mobile UI technology when you reach that step. The core won't change.

---

## 5. Architecture for the real-time part

```
┌───────────────────────────────────────────────┐
│ UI (swappable): CLI · desktop GUI · mobile    │
└───────────────▲───────────────────────────────┘
                │ reads results (pitch, spectrum) — never touches audio thread
┌───────────────┴───────────────────────────────┐
│ Analysis thread: frames → FFT / YIN → results │
└───────────────▲───────────────────────────────┘
                │ lock-free ring buffer (single producer, single consumer)
┌───────────────┴───────────────────────────────┐
│ Audio callback (real-time thread): copy only  │
└───────────────▲───────────────────────────────┘
                │ adapter interface: IAudioSource
     miniaudio mic · WAV file · synthetic generator (tests)
```

Rules:
- **DSP blocks are pure functions or classes working on buffers.** No I/O, no threads, no UI, so unit testing them is easy.
- **The audio callback must never allocate memory, take a lock, log, or do heavy work.** It only copies samples into the ring buffer.
- **Audio input sits behind an interface** (`IAudioSource`). Tests and the command-line tool use a file or a synthetic source; the app uses the mic. Hardware is never needed in unit tests.
- Results go to the UI in a thread-safe way (atomic values or a second queue).

### Domain facts to design for
- **Lowest notes and window size.** YIN needs about 2 periods of the lowest note to detect it:
  - Guitar low E is 82 Hz, so a window of about 25 ms (2048 samples at 48 kHz is fine).
  - Tenor sax lowest note is concert A♭2 ≈ 104 Hz, which is fine.
  - Piano's lowest note, A0, is 27.5 Hz, which needs a window of about 75 ms or more. That's a **trade-off between delay and how low you can detect**, so make the window **configurable per instrument**.
- **Tenor sax is a B♭ instrument.** Written notes sound **a major ninth lower**. The tuner should be able to show **written or concert** pitch, and notation must handle the transposition. Put this in **D3 Note mapping** as an "instrument profile".
- **Reference pitch** A4 = 440 Hz by default, configurable.
- **Piano is tuned slightly "stretched"** (its strings' overtones run sharp, so tuners deliberately deviate from pure math). A piano tuner is a niche feature; for piano, "detect which note is playing" is enough.
- **Low frequencies and FFT resolution.** Resolution = sample rate / FFT size; for example 48000 / 4096 ≈ 11.7 Hz per bin. That's too coarse to tune by FFT peak alone, which is **why you need a time-based method like YIN** for accuracy within a few cents. The FFT is for the *display*.

---

## 6. Testing strategy (every block)

- **Synthetic signals** with known answers: a pure sine (440 Hz → A4, 0 cents), sines detuned by +7 cents, sines with harmonics (realistic timbre), a missing fundamental, added noise, silence.
- **Tolerances:** e.g. YIN on a clean sine must be within ±1 cent, and the FFT peak within ±1 bin.
- **Cross-checks:** your own FFT against pocketfft/KissFFT; your own YIN against aubio on the same input.
- **Golden files:** short real recordings (one guitar string, one sax note, one piano key) with expected results. Keep them in the repo.
- **Edge cases:** buffer boundaries, the ring buffer wrapping around and running over, different sample rates (44.1 vs 48 kHz).
- **Real-time safety:** a test (or a debug build check) that the audio callback never allocates memory.

---

## 7. Roadmap: each step delivers something usable

| Step | Delivers | Blocks | You can... |
|------|----------|--------|-----------|
| **R0** | Project skeleton: CMake, test framework, test signal generator, WAV reader | A, tests | Run `ctest` |
| **R1** | **Command-line pitch tool** on WAV files | D2, D3 | `pitch guitar_E.wav` → `E2  -3 cents` |
| **R2** | **Live tuner in the terminal** (desktop mic) | + audio input, ring buffer | Tune your guitar and sax for real |
| **R3** | **Live spectrum** + desktop GUI | D1, J | See harmonics; compare guitar, sax and piano sounds |
| **R4** | Instrument profiles (guitar, tenor sax B♭, piano), A4 setting | D3 | Read written or concert pitch on sax |
| **R5** | **Mobile app** (tuner + spectrum) | Same core + mobile UI | Use it on your phone |
| **B1** | **Sax note tracker** (bridge to offline) | + D4 onsets, segmentation | Play a phrase → list of notes / MIDI file |
| **B2** | **Sax → MusicXML** | + F (basic) | Play a phrase → sheet music in MuseScore |
| Later | Separation, chord transcription for guitar/piano, PC↔phone link, editor | C, E, H | |

R0–R3 can all be built and tested on desktop alone. B1–B2 reach your score goal without any machine learning.

---

## 8. Remaining open questions

1. **Which phone OS?** Android, iOS or both? (iOS builds need a Mac.) This affects the audio backend (Oboe vs Core Audio; miniaudio covers both).
2. **Mobile UI technology:** JUCE, native, Flutter or Qt? Can wait until R5.
3. **Desktop GUI for R3:** something lightweight for learning (Dear ImGui is a great fit for live visuals and debugging) or the same technology as mobile?
4. **Sax tuner display:** written pitch by default (what a sax player reads), with concert pitch as an option?
5. **Write your own FFT/YIN, or use libraries?** Suggestion: write your own and test them against libraries. That's where the learning is.
6. **PC↔phone link:** what goes over it (audio to the PC, results back)? Later, with the offline phase.

---

## 9. Summary

- **Focus now:** real-time tuner and live spectrum, in **C++**, with **no blockers**. C++ is the right tool for this.
- **Most real-time blocks are reused offline:** audio I/O, FFT, pitch detection, note mapping, visualization, and test tools.
- **Saxophone shortcut:** tuner pitch detection + onset detection = a solo-sax transcriber, with no separation or machine learning. That's your score goal.
- **The only C++ friction is offline:** the ML models (Python), handled through file formats, ONNX Runtime, or a Python process on the PC.
- **Order:** desktop CLI → live terminal tuner → spectrum GUI → mobile → sax transcription.
