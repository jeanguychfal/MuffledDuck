#include "muffledduck/core/SincFilters.hpp"

#include <cmath>
#include <cstddef>
#include <numbers>

namespace muffledduck::core {
namespace {

constexpr std::uint32_t kHalfTaps = 8;  ///< Of the low-pass, for each sample left out.
constexpr double kCutoff = 0.9;

}  // namespace

double sinc(double x) noexcept {
    if (x == 0.0) {
        return 1.0;
    }
    return std::sin(std::numbers::pi * x) / (std::numbers::pi * x);
}

double besselI0(double x) noexcept {
    double sum = 1.0;
    double term = 1.0;
    for (int k = 1; term > sum * 1e-17; ++k) {
        const double factor = x / (2.0 * k);
        term *= factor * factor;
        sum += term;
    }
    return sum;
}

std::vector<float> makeLowPass(std::uint32_t decimation) {
    const int half = static_cast<int>(kHalfTaps * decimation);
    std::vector<float> taps(static_cast<std::size_t>(2 * half + 1));
    double sum = 0.0;
    for (int i = -half; i <= half; ++i) {
        // Not sinc(): the products are in another order there, and the taps must stay the same to the bit.
        const double x = std::numbers::pi * kCutoff * i / decimation;
        const double ratio = i == 0 ? 1.0 : std::sin(x) / x;
        const double value = ratio * (0.5 + 0.5 * std::cos(std::numbers::pi * i / (half + 1)));
        taps[static_cast<std::size_t>(i + half)] = static_cast<float>(value);
        sum += value;
    }
    for (float& tap : taps) {
        tap = static_cast<float>(tap / sum);
    }
    return taps;
}

}  // namespace muffledduck::core
