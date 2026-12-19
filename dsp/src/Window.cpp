#include "muffledduck/dsp/Window.hpp"

#include <algorithm>
#include <cmath>
#include <numbers>

namespace muffledduck::dsp {

std::vector<float> makeWindow(WindowType type, std::size_t size) {
    std::vector<float> window(size, 1.0f);
    if (type == WindowType::Rectangular || size == 0) {
        return window;
    }
    const double a0 = type == WindowType::Hann ? 0.5 : 0.54;
    const double a1 = 1.0 - a0;
    for (std::size_t n = 0; n < size; ++n) {
        const double phase = 2.0 * std::numbers::pi * static_cast<double>(n) / static_cast<double>(size);
        window[n] = static_cast<float>(a0 - a1 * std::cos(phase));
    }
    return window;
}

void applyWindow(std::span<const float> window, std::span<const float> input, std::span<float> output) noexcept {
    const std::size_t count = std::min({window.size(), input.size(), output.size()});
    for (std::size_t i = 0; i < count; ++i) {
        output[i] = window[i] * input[i];
    }
}

double coherentGain(std::span<const float> window) noexcept {
    double sum = 0.0;
    for (const float w : window) {
        sum += static_cast<double>(w);
    }
    return sum;
}

}  // namespace muffledduck::dsp
