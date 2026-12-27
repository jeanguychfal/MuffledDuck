#include "muffledduck/beat/Rises.hpp"

#include <algorithm>
#include <cmath>
#include <numbers>
#include <stdexcept>

namespace muffledduck::beat {
namespace {

constexpr std::uint32_t kLowestRate = 8000;
constexpr std::uint32_t kHighestRate = 192000;
constexpr double kWindowSeconds = 0.021;  ///< At least; the next power of two of samples.
constexpr std::size_t kBands = 24;
constexpr double kLowestHz = 40.0;
constexpr double kHighestHz = 11000.0;
constexpr double kHighestShare = 0.45;  ///< Of the rate, for a slow one.
constexpr std::size_t kValuesPerStep = 5 * kRisesPerSecond;
constexpr std::size_t kBack = 3;  ///< Values between the two that are compared.
constexpr float kReferenceShare = 0.01f;
constexpr float kReferenceFloor = 1e-9f;

}  // namespace

Rises::Rises(core::ISampleSource& sound, std::uint32_t sampleRate) : m_sound(sound), m_sampleRate(sampleRate) {
    if (sampleRate < kLowestRate || sampleRate > kHighestRate) {
        throw std::invalid_argument("Rises: the sample rate must be 8000 to 192000");
    }
    const std::size_t size = dsp::Fft::nextPowerOfTwo(static_cast<std::size_t>(std::ceil(kWindowSeconds * sampleRate)));
    m_fft.prepare(size);
    m_spectrum.resize(size);
    m_window.resize(size);
    for (std::size_t i = 0; i < size; ++i) {
        const double phase = (static_cast<double>(i) + 0.5) / static_cast<double>(size);
        m_window[i] = static_cast<float>(0.5 - 0.5 * std::cos(2.0 * std::numbers::pi * phase));
    }

    const double highest = std::min(kHighestHz, kHighestShare * sampleRate);
    std::size_t previous = 0;
    for (std::size_t band = 0; band <= kBands; ++band) {
        const double hz = kLowestHz * std::pow(highest / kLowestHz, static_cast<double>(band) / kBands);
        const std::size_t bin = static_cast<std::size_t>(std::llround(hz * static_cast<double>(size) / sampleRate));
        previous = std::max(previous + 1, bin);  // one bin or more
        m_edges.push_back(previous);
    }

    m_total = static_cast<std::size_t>(sound.numFrames() * kRisesPerSecond / sampleRate);
    m_energies.resize(m_total * kBands);
}

std::int64_t Rises::windowStart(std::size_t t) const noexcept {
    const std::uint64_t middle = (t * static_cast<std::uint64_t>(m_sampleRate) + kRisesPerSecond / 2) / kRisesPerSecond;
    return static_cast<std::int64_t>(middle) - static_cast<std::int64_t>(m_window.size() / 2);
}

bool Rises::step() {
    if (m_finished) {
        return true;
    }
    if (m_done < m_total) {
        const std::size_t end = std::min(m_done + kValuesPerStep, m_total);
        energies(m_done, end);
        m_done = end;
    }
    if (m_done == m_total) {
        finish();
    }
    return m_finished;
}

void Rises::energies(std::size_t first, std::size_t end) {
    const std::size_t size = m_window.size();
    const std::int64_t from = windowStart(first);
    const std::int64_t to = windowStart(end - 1) + static_cast<std::int64_t>(size);
    // Outside the sound, silence.
    m_samples.assign(static_cast<std::size_t>(to - from), 0.0f);
    const std::int64_t readFrom = std::max<std::int64_t>(from, 0);
    const std::int64_t readTo = std::min(to, static_cast<std::int64_t>(m_sound.numFrames()));
    if (readTo > readFrom) {
        m_sound.read(static_cast<std::uint64_t>(readFrom),
                     std::span<float>(m_samples).subspan(static_cast<std::size_t>(readFrom - from),
                                                         static_cast<std::size_t>(readTo - readFrom)));
    }

    // Two values for one FFT: one window as the real part, the next as the imaginary one.
    for (std::size_t t = first; t < end; t += 2) {
        const bool two = t + 1 < end;
        const std::size_t one = static_cast<std::size_t>(windowStart(t) - from);
        const std::size_t other = two ? static_cast<std::size_t>(windowStart(t + 1) - from) : 0;
        for (std::size_t i = 0; i < size; ++i) {
            const float imaginary = two ? m_samples[other + i] * m_window[i] : 0.0f;
            m_spectrum[i] = {m_samples[one + i] * m_window[i], imaginary};
        }
        m_fft.forward(m_spectrum);
        for (std::size_t band = 0; band < kBands; ++band) {
            float real = 0.0f;
            float imaginary = 0.0f;
            for (std::size_t k = m_edges[band]; k < m_edges[band + 1] && k < size / 2; ++k) {
                const std::complex<float> here = m_spectrum[k];
                const std::complex<float> mirror = std::conj(m_spectrum[size - k]);
                real += std::norm(here + mirror);
                imaginary += std::norm(here - mirror);
            }
            m_energies[t * kBands + band] = 0.25f * real;
            if (two) {
                m_energies[(t + 1) * kBands + band] = 0.25f * imaginary;
            }
        }
    }
}

void Rises::finish() {
    double sum = 0.0;
    for (const float energy : m_energies) {
        sum += energy;
    }
    const float mean = m_energies.empty() ? 0.0f : static_cast<float>(sum / static_cast<double>(m_energies.size()));
    const float reference = kReferenceShare * mean + kReferenceFloor;
    for (float& energy : m_energies) {
        energy = std::log1p(energy / reference);
    }

    m_values.assign(m_total, 0.0f);
    for (std::size_t t = kBack; t < m_total; ++t) {
        const float* now = &m_energies[t * kBands];
        const float* before = &m_energies[(t - kBack) * kBands];
        float rise = 0.0f;
        for (std::size_t band = 0; band < kBands; ++band) {
            // The neighbour bands too, so that a vibrato or the beating of a chord is no rise.
            float loudest = before[band];
            if (band > 0) {
                loudest = std::max(loudest, before[band - 1]);
            }
            if (band + 1 < kBands) {
                loudest = std::max(loudest, before[band + 1]);
            }
            rise += std::max(0.0f, now[band] - loudest);
        }
        m_values[t] = rise;
    }
    m_energies = {};
    m_samples = {};
    m_finished = true;
}

int Rises::permille() const noexcept {
    if (m_finished) {
        return 1000;
    }
    // 1000 only when the values are there.
    return m_total == 0 ? 0 : static_cast<int>(m_done * 999 / m_total);
}

}  // namespace muffledduck::beat
