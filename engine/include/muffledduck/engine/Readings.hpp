#pragma once

#include "muffledduck/dsp/SpectrumAnalyzer.hpp"
#include "muffledduck/profiles/InstrumentProfile.hpp"

#include <array>
#include <cstddef>
#include <cstdint>

namespace muffledduck::engine {

/// What the tuner shows. Plain data, published by the engine for any UI to read.
struct TunerReading {
    bool hasPitch = false;
    float frequencyHz = 0.0f;   ///< Concert pitch, median-filtered.
    int midi = 0;               ///< Displayed note, concert pitch.
    int writtenMidi = 0;        ///< Displayed note as written for the instrument (tenor sax: +14).
    float cents = 0.0f;         ///< From the displayed note, + = sharp.
    float confidence = 0.0f;    ///< YIN confidence of the last frame, 0..1.
    float levelDb = -120.0f;    ///< Input level (RMS of the analysis window), dBFS.
    int guitarString = 0;       ///< Open string within a semitone (6 = low E .. 1 = high E), 0 = none.
    float guitarStringCents = 0.0f;
    bool tuningAdvice = true;   ///< False for piano (stretch tuning): show the note, not "in tune".
    profiles::InstrumentId instrument = profiles::InstrumentId::Guitar;
    float a4Hz = 440.0f;
    std::uint64_t sequence = 0; ///< Increases with every analysis frame.
};

/// The live spectrum. Large (tens of kB): read it in place through AnalysisEngine::spectrum().
struct SpectrumSnapshot {
    static constexpr std::size_t kMaxFftSize = 16384;
    static constexpr std::size_t kMaxBins = kMaxFftSize / 2 + 1;
    static constexpr std::size_t kBands = 256;
    static constexpr std::size_t kMaxHarmonics = 8;
    static constexpr std::size_t kMaxPeaks = 8;
    static constexpr float kBandMinHz = 20.0f;
    static constexpr float kBandMaxHz = 16000.0f;

    std::array<float, kMaxBins> binsDb{};  ///< dBFS, bins 0 .. numBins-1 (DC .. Nyquist).
    std::size_t numBins = 0;
    float binHz = 0.0f;
    float sampleRate = 0.0f;

    /// The spectrum reduced to kBands log-spaced bands from kBandMinHz to bandMaxHz (for small displays).
    std::array<float, kBands> bandsDb{};
    float bandMaxHz = kBandMaxHz;

    float fundamentalHz = 0.0f;  ///< From the tuner; 0 = no pitch.
    std::array<float, kMaxHarmonics> harmonicLevelsDb{};  ///< Level at k * fundamental, k = 1..8.
    std::array<dsp::SpectrumPeak, kMaxPeaks> peaks{};
    std::size_t numPeaks = 0;
    std::uint64_t sequence = 0;
};

}  // namespace muffledduck::engine
