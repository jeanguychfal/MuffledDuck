#include "muffledduck/dsp/YinPitchDetector.hpp"

#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace muffledduck::dsp {

void YinPitchDetector::prepare(const YinSettings& settings) {
    if (!Fft::isPowerOfTwo(settings.windowSize) || settings.windowSize < 64) {
        throw std::invalid_argument("YIN window must be a power of two >= 64");
    }
    if (settings.sampleRate <= 0.0 || settings.minFrequencyHz <= 0.0 ||
        settings.maxFrequencyHz <= settings.minFrequencyHz) {
        throw std::invalid_argument("YIN: invalid sample rate or frequency range");
    }
    m_settings = settings;
    m_integration = settings.windowSize / 2;
    m_minLag = std::max<std::size_t>(2, static_cast<std::size_t>(std::floor(settings.sampleRate / settings.maxFrequencyHz)));
    m_maxLag = static_cast<std::size_t>(std::ceil(settings.sampleRate / settings.minFrequencyHz));
    // The lag search needs maxLag + 1 inside the integration span.
    if (m_maxLag + 1 >= m_integration) {
        throw std::invalid_argument("YIN window too short for the lowest frequency");
    }
    if (m_minLag >= m_maxLag) {
        throw std::invalid_argument("YIN: frequency range too narrow");
    }
    m_fft.prepare(settings.windowSize);
    m_signalSpectrum.assign(settings.windowSize, {});
    m_headSpectrum.assign(settings.windowSize, {});
    m_difference.assign(m_maxLag + 2, 0.0f);
    m_cmndf.assign(m_maxLag + 2, 1.0f);
}

void YinPitchDetector::directDifference(std::span<const float> window, std::size_t integration,
                                        std::span<float> out) noexcept {
    for (std::size_t tau = 0; tau < out.size(); ++tau) {
        double sum = 0.0;
        for (std::size_t j = 0; j < integration && j + tau < window.size(); ++j) {
            const double delta = static_cast<double>(window[j]) - static_cast<double>(window[j + tau]);
            sum += delta * delta;
        }
        out[tau] = static_cast<float>(sum);
    }
}

void YinPitchDetector::computeDifference(std::span<const float> window) noexcept {
    // d(tau) = sum_{j<W} (x_j - x_{j+tau})^2 = e(0) + e(tau) - 2 c(tau), where
    // e(tau) = sum_{j<W} x_{j+tau}^2 and c(tau) = sum_{j<W} x_j x_{j+tau}.
    // c is a cross-correlation of the first W samples with the whole window: conj(FFT(head)) * FFT(x).
    // j + tau < 2W = N, so the circular FFT correlation never wraps for the lags we read.
    const std::size_t size = m_settings.windowSize;
    for (std::size_t i = 0; i < size; ++i) {
        m_signalSpectrum[i] = {window[i], 0.0f};
        m_headSpectrum[i] = {i < m_integration ? window[i] : 0.0f, 0.0f};
    }
    m_fft.forward(m_signalSpectrum);
    m_fft.forward(m_headSpectrum);
    for (std::size_t i = 0; i < size; ++i) {
        m_signalSpectrum[i] *= std::conj(m_headSpectrum[i]);
    }
    m_fft.inverse(m_signalSpectrum);

    double energyHead = 0.0;
    for (std::size_t j = 0; j < m_integration; ++j) {
        energyHead += static_cast<double>(window[j]) * static_cast<double>(window[j]);
    }
    double energyShifted = energyHead;  // e(tau), slid one sample per lag
    for (std::size_t tau = 0; tau < m_difference.size(); ++tau) {
        if (tau > 0) {
            const double leaving = window[tau - 1];
            const double entering = window[tau + m_integration - 1];
            energyShifted += entering * entering - leaving * leaving;
        }
        const double value = energyHead + energyShifted - 2.0 * static_cast<double>(m_signalSpectrum[tau].real());
        m_difference[tau] = static_cast<float>(std::max(0.0, value));
    }
}

PitchEstimate YinPitchDetector::detect(std::span<const float> frame) noexcept {
    PitchEstimate estimate;
    const std::size_t size = m_settings.windowSize;
    if (size == 0 || frame.size() < size) {
        return estimate;
    }
    const std::span<const float> window = frame.subspan(frame.size() - size, size);

    double sumSquares = 0.0;
    for (const float sample : window) {
        sumSquares += static_cast<double>(sample) * static_cast<double>(sample);
    }
    estimate.rms = static_cast<float>(std::sqrt(sumSquares / static_cast<double>(size)));
    if (estimate.rms < m_settings.silenceRms) {
        return estimate;
    }

    computeDifference(window);

    // Cumulative mean normalized difference: removes the dip at tau = 0 and scales to ~1.
    m_cmndf[0] = 1.0f;
    double runningSum = 0.0;
    for (std::size_t tau = 1; tau < m_cmndf.size(); ++tau) {
        runningSum += static_cast<double>(m_difference[tau]);
        m_cmndf[tau] = runningSum > 0.0
                           ? static_cast<float>(static_cast<double>(m_difference[tau]) * static_cast<double>(tau) / runningSum)
                           : 1.0f;
    }

    // First dip below the threshold, then follow it down to its local minimum.
    std::size_t best = 0;
    for (std::size_t tau = m_minLag; tau <= m_maxLag; ++tau) {
        if (m_cmndf[tau] < m_settings.threshold) {
            while (tau + 1 <= m_maxLag && m_cmndf[tau + 1] < m_cmndf[tau]) {
                ++tau;
            }
            best = tau;
            break;
        }
    }
    bool belowThreshold = best != 0;
    if (!belowThreshold) {
        // No clear period: report the global minimum with its (low) confidence.
        best = m_minLag;
        for (std::size_t tau = m_minLag; tau <= m_maxLag; ++tau) {
            if (m_cmndf[tau] < m_cmndf[best]) {
                best = tau;
            }
        }
    }

    // Parabolic interpolation through the minimum and its neighbours.
    double lag = static_cast<double>(best);
    const double left = m_cmndf[best - 1];
    const double centre = m_cmndf[best];
    const double right = m_cmndf[best + 1];
    const double denominator = left - 2.0 * centre + right;
    if (denominator > 0.0) {
        const double offset = 0.5 * (left - right) / denominator;
        if (std::fabs(offset) < 1.0) {
            lag += offset;
        }
    }

    estimate.frequencyHz = static_cast<float>(m_settings.sampleRate / lag);
    estimate.confidence = std::clamp(1.0f - m_cmndf[best], 0.0f, 1.0f);
    estimate.voiced = belowThreshold;
    return estimate;
}

}  // namespace muffledduck::dsp
