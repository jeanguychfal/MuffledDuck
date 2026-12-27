#pragma once

#include <cstdint>
#include <vector>

namespace muffledduck::core {

/// sin(pi x) / (pi x), and 1 at 0.
[[nodiscard]] double sinc(double x) noexcept;

/// The modified Bessel function of the first kind, order 0, for Kaiser windows. Not every standard library has
/// std::cyl_bessel_i.
[[nodiscard]] double besselI0(double x) noexcept;

/// The taps of the low-pass to apply before one sample is kept out of `decimation` (at least 1): a sinc in a Hann
/// window, cut at 0.9 of the new highest frequency, with 8 taps on each side for each sample left out. An odd number
/// of taps, symmetric, whose sum is 1.
[[nodiscard]] std::vector<float> makeLowPass(std::uint32_t decimation);

}  // namespace muffledduck::core
