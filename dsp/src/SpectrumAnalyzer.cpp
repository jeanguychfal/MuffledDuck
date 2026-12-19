#include "muffledduck/dsp/SpectrumAnalyzer.hpp"

#include <algorithm>
#include <cmath>

namespace muffledduck::dsp {

void SpectrumAnalyzer::prepare(std::size_t fftSize, double sampleRate, WindowType window) {
    m_fft.prepare(fftSize);
    m_sampleRate = sampleRate;
    m_window = makeWindow(window, fftSize);
    // Peak of a sine of amplitude A in a one-sided spectrum: A * sum(w) / 2.
    m_amplitudeScale = 2.0 / coherentGain(m_window);
    m_buffer.assign(fftSize, {});
    m_magnitudesDb.assign(fftSize / 2 + 1, kFloorDb);
}

void SpectrumAnalyzer::analyze(std::span<const float> frame) noexcept {
    const std::size_t size = m_fft.size();
    if (size == 0 || frame.size() < size) {
        return;
    }
    const std::span<const float> last = frame.subspan(frame.size() - size, size);
    for (std::size_t i = 0; i < size; ++i) {
        m_buffer[i] = {m_window[i] * last[i], 0.0f};
    }
    m_fft.forward(m_buffer);
    const double floorAmplitude = std::pow(10.0, static_cast<double>(kFloorDb) / 20.0);
    for (std::size_t bin = 0; bin < m_magnitudesDb.size(); ++bin) {
        const double amplitude = static_cast<double>(std::abs(m_buffer[bin])) * m_amplitudeScale;
        m_magnitudesDb[bin] = static_cast<float>(20.0 * std::log10(std::max(amplitude, floorAmplitude)));
    }
}

float SpectrumAnalyzer::levelAtDb(double frequencyHz) const noexcept {
    if (m_magnitudesDb.empty() || frequencyHz < 0.0) {
        return kFloorDb;
    }
    const double bin = frequencyHz / binHz();
    const std::ptrdiff_t centre = static_cast<std::ptrdiff_t>(std::lround(bin));
    const std::ptrdiff_t last = static_cast<std::ptrdiff_t>(m_magnitudesDb.size()) - 1;
    if (centre > last) {
        return kFloorDb;
    }
    float best = kFloorDb;
    for (std::ptrdiff_t i = std::max<std::ptrdiff_t>(0, centre - 1); i <= std::min(last, centre + 1); ++i) {
        best = std::max(best, m_magnitudesDb[static_cast<std::size_t>(i)]);
    }
    return best;
}

std::size_t SpectrumAnalyzer::findPeaks(std::span<SpectrumPeak> out, float minDb) const noexcept {
    std::size_t count = 0;
    if (m_magnitudesDb.size() < 3) {
        return 0;
    }
    for (std::size_t bin = 1; bin + 1 < m_magnitudesDb.size(); ++bin) {
        const float centre = m_magnitudesDb[bin];
        if (centre < minDb || centre < m_magnitudesDb[bin - 1] || centre <= m_magnitudesDb[bin + 1]) {
            continue;
        }
        const double left = m_magnitudesDb[bin - 1];
        const double right = m_magnitudesDb[bin + 1];
        const double denominator = left - 2.0 * static_cast<double>(centre) + right;
        double offset = 0.0;
        if (denominator < 0.0) {
            offset = std::clamp(0.5 * (left - right) / denominator, -0.5, 0.5);
        }
        const SpectrumPeak peak{static_cast<float>((static_cast<double>(bin) + offset) * binHz()),
                                static_cast<float>(static_cast<double>(centre) - 0.25 * (left - right) * offset)};
        // Keep the loudest `out.size()` peaks, sorted, by insertion.
        std::size_t position = count;
        while (position > 0 && out[position - 1].levelDb < peak.levelDb) {
            if (position < out.size()) {
                out[position] = out[position - 1];
            }
            --position;
        }
        if (position < out.size()) {
            out[position] = peak;
            count = std::min(count + 1, out.size());
        }
    }
    return count;
}

float SpectrumAnalyzer::interpolatedDb(double bin) const noexcept {
    const double clamped = std::clamp(bin, 0.0, static_cast<double>(m_magnitudesDb.size() - 1));
    const std::size_t below = static_cast<std::size_t>(std::floor(clamped));
    const std::size_t above = std::min(below + 1, m_magnitudesDb.size() - 1);
    const double fraction = clamped - static_cast<double>(below);
    return static_cast<float>((1.0 - fraction) * m_magnitudesDb[below] + fraction * m_magnitudesDb[above]);
}

void SpectrumAnalyzer::toLogBands(std::span<float> bandsDb, double minHz, double maxHz) const noexcept {
    if (bandsDb.empty() || m_magnitudesDb.empty() || minHz <= 0.0 || maxHz <= minHz) {
        std::fill(bandsDb.begin(), bandsDb.end(), kFloorDb);
        return;
    }
    const double ratio = std::log(maxHz / minHz);
    const double count = static_cast<double>(bandsDb.size());
    for (std::size_t band = 0; band < bandsDb.size(); ++band) {
        const double lowHz = minHz * std::exp(ratio * static_cast<double>(band) / count);
        const double highHz = minHz * std::exp(ratio * static_cast<double>(band + 1) / count);
        const double lowBin = lowHz / binHz();
        const double highBin = highHz / binHz();
        const std::size_t first = static_cast<std::size_t>(std::ceil(lowBin));
        const std::size_t last = static_cast<std::size_t>(std::floor(highBin));
        if (last < first || last >= m_magnitudesDb.size()) {
            // Narrower than one bin (or past Nyquist): interpolate at the band centre.
            bandsDb[band] = interpolatedDb(std::sqrt(lowBin * highBin));
            continue;
        }
        float best = kFloorDb;
        for (std::size_t bin = first; bin <= last; ++bin) {
            best = std::max(best, m_magnitudesDb[bin]);
        }
        bandsDb[band] = best;
    }
}

}  // namespace muffledduck::dsp
