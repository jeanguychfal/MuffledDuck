#pragma once

#include "muffledduck/dsp/Fft.hpp"
#include "muffledduck/dsp/Window.hpp"

#include <complex>
#include <cstddef>
#include <span>
#include <vector>

namespace muffledduck::dsp {

struct SpectrumPeak {
    float frequencyHz = 0.0f;
    float levelDb = 0.0f;
};

/// Windowed FFT magnitude spectrum in dBFS: a full-scale sine (amplitude 1) reads 0 dB at its bin.
/// prepare() allocates; everything else does not.
class SpectrumAnalyzer {
public:
    static constexpr float kFloorDb = -120.0f;

    SpectrumAnalyzer() = default;
    SpectrumAnalyzer(std::size_t fftSize, double sampleRate, WindowType window = WindowType::Hann) {
        prepare(fftSize, sampleRate, window);
    }

    void prepare(std::size_t fftSize, double sampleRate, WindowType window = WindowType::Hann);

    /// Analyzes the last fftSize() samples of frame (does nothing if frame is shorter).
    void analyze(std::span<const float> frame) noexcept;

    [[nodiscard]] std::size_t fftSize() const noexcept { return m_fft.size(); }
    [[nodiscard]] double sampleRate() const noexcept { return m_sampleRate; }
    [[nodiscard]] double binHz() const noexcept { return m_sampleRate / static_cast<double>(m_fft.size()); }
    /// Bins 0 .. fftSize/2 (DC to Nyquist), in dBFS.
    [[nodiscard]] std::span<const float> magnitudesDb() const noexcept { return m_magnitudesDb; }

    /// Highest level within +-1 bin of the frequency (kFloorDb outside the spectrum).
    [[nodiscard]] float levelAtDb(double frequencyHz) const noexcept;

    /// Local maxima above minDb, loudest first, with parabolic interpolation of frequency and level.
    /// Returns how many were written to out.
    std::size_t findPeaks(std::span<SpectrumPeak> out, float minDb) const noexcept;

    /// Reduces the spectrum to bands spaced evenly on a log-frequency axis between minHz and maxHz
    /// (each band = its loudest bin; bands narrower than a bin are interpolated). For displays.
    void toLogBands(std::span<float> bandsDb, double minHz, double maxHz) const noexcept;

private:
    [[nodiscard]] float interpolatedDb(double bin) const noexcept;

    Fft m_fft;
    double m_sampleRate = 48000.0;
    std::vector<float> m_window;
    double m_amplitudeScale = 1.0;
    std::vector<std::complex<float>> m_buffer;
    std::vector<float> m_magnitudesDb;
};

}  // namespace muffledduck::dsp
