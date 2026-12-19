#include "muffledduck/dsp/Fft.hpp"

#include <cmath>
#include <numbers>
#include <stdexcept>
#include <utility>

namespace muffledduck::dsp {

std::size_t Fft::nextPowerOfTwo(std::size_t value) noexcept {
    std::size_t result = 1;
    while (result < value) {
        result <<= 1U;
    }
    return result;
}

void Fft::prepare(std::size_t size) {
    if (size < 2 || !isPowerOfTwo(size)) {
        throw std::invalid_argument("Fft size must be a power of two >= 2");
    }
    m_size = size;

    m_twiddles.resize(size / 2);
    for (std::size_t k = 0; k < size / 2; ++k) {
        // Computed in double so large sizes keep full float accuracy.
        const double angle = -2.0 * std::numbers::pi * static_cast<double>(k) / static_cast<double>(size);
        m_twiddles[k] = {static_cast<float>(std::cos(angle)), static_cast<float>(std::sin(angle))};
    }

    std::size_t bits = 0;
    while ((std::size_t{1} << bits) < size) {
        ++bits;
    }
    m_bitReversed.resize(size);
    for (std::size_t i = 0; i < size; ++i) {
        std::size_t reversed = 0;
        for (std::size_t b = 0; b < bits; ++b) {
            if ((i >> b) & 1U) {
                reversed |= std::size_t{1} << (bits - 1 - b);
            }
        }
        m_bitReversed[i] = reversed;
    }
}

void Fft::forward(std::span<std::complex<float>> data) const noexcept {
    transform(data, false);
}

void Fft::inverse(std::span<std::complex<float>> data) const noexcept {
    transform(data, true);
    const float scale = 1.0f / static_cast<float>(m_size);
    for (std::complex<float>& value : data) {
        value *= scale;
    }
}

void Fft::transform(std::span<std::complex<float>> data, bool inverse) const noexcept {
    if (data.size() != m_size || m_size == 0) {
        return;
    }
    for (std::size_t i = 0; i < m_size; ++i) {
        const std::size_t j = m_bitReversed[i];
        if (i < j) {
            std::swap(data[i], data[j]);
        }
    }
    // Butterflies: blocks of length 2, 4, ..., N.
    for (std::size_t length = 2; length <= m_size; length <<= 1U) {
        const std::size_t half = length / 2;
        const std::size_t twiddleStep = m_size / length;
        for (std::size_t start = 0; start < m_size; start += length) {
            for (std::size_t k = 0; k < half; ++k) {
                std::complex<float> w = m_twiddles[k * twiddleStep];
                if (inverse) {
                    w = std::conj(w);
                }
                const std::complex<float> odd = w * data[start + k + half];
                const std::complex<float> even = data[start + k];
                data[start + k] = even + odd;
                data[start + k + half] = even - odd;
            }
        }
    }
}

}  // namespace muffledduck::dsp
