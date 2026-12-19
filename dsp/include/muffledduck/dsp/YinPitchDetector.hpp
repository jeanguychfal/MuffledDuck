#pragma once

#include "muffledduck/dsp/Fft.hpp"

#include <complex>
#include <cstddef>
#include <span>
#include <vector>

namespace muffledduck::dsp {

struct YinSettings {
    double sampleRate = 48000.0;
    /// Samples analyzed per estimate (power of two). The lowest detectable period is windowSize / 2.
    std::size_t windowSize = 2048;
    double minFrequencyHz = 60.0;
    double maxFrequencyHz = 1500.0;
    /// YIN absolute threshold on the normalized difference: the first dip below it is the period.
    float threshold = 0.15f;
    /// Frames quieter than this RMS level are "no pitch" (0.001 is about -60 dBFS).
    float silenceRms = 0.001f;
};

struct PitchEstimate {
    bool voiced = false;
    float frequencyHz = 0.0f;
    /// 1 - normalized difference at the chosen period: near 1 for a clean periodic signal.
    float confidence = 0.0f;
    float rms = 0.0f;
};

/// YIN fundamental-frequency estimator (de Cheveigné & Kawahara, 2002).
///
/// Steps: difference function d(tau) (computed through an FFT cross-correlation, so cost is
/// O(N log N)), cumulative mean normalized difference (CMNDF), absolute threshold, local minimum,
/// parabolic interpolation. prepare() allocates; detect() does not.
class YinPitchDetector {
public:
    YinPitchDetector() = default;
    explicit YinPitchDetector(const YinSettings& settings) { prepare(settings); }

    /// Throws std::invalid_argument if the settings cannot work (window not a power of two,
    /// minFrequencyHz too low for the window, ...).
    void prepare(const YinSettings& settings);

    /// Uses the last windowSize() samples of frame (frame must hold at least that many;
    /// otherwise returns "no pitch").
    [[nodiscard]] PitchEstimate detect(std::span<const float> frame) noexcept;

    [[nodiscard]] const YinSettings& settings() const noexcept { return m_settings; }
    [[nodiscard]] std::size_t windowSize() const noexcept { return m_settings.windowSize; }
    [[nodiscard]] std::size_t minLag() const noexcept { return m_minLag; }
    [[nodiscard]] std::size_t maxLag() const noexcept { return m_maxLag; }

    /// After detect(): d(tau) and CMNDF(tau) for tau = 0 .. maxLag()+1 (exposed for tests and plots).
    [[nodiscard]] std::span<const float> difference() const noexcept { return m_difference; }
    [[nodiscard]] std::span<const float> normalizedDifference() const noexcept { return m_cmndf; }

    /// Reference O(N * maxLag) difference function, for tests.
    static void directDifference(std::span<const float> window, std::size_t integration, std::span<float> out) noexcept;

private:
    void computeDifference(std::span<const float> window) noexcept;

    YinSettings m_settings;
    std::size_t m_integration = 0;  ///< W: samples summed per lag (windowSize / 2).
    std::size_t m_minLag = 2;
    std::size_t m_maxLag = 0;
    Fft m_fft;
    std::vector<std::complex<float>> m_signalSpectrum;
    std::vector<std::complex<float>> m_headSpectrum;
    std::vector<float> m_difference;
    std::vector<float> m_cmndf;
};

}  // namespace muffledduck::dsp
