#pragma once

#include <cstddef>
#include <span>
#include <vector>

namespace muffledduck::dsp {

enum class WindowType { Rectangular, Hann, Hamming };

/// Periodic window of the given length (the form used for spectral analysis:
/// w[n] = 0.5 - 0.5 cos(2 pi n / N) for Hann).
[[nodiscard]] std::vector<float> makeWindow(WindowType type, std::size_t size);

/// Writes window[i] * input[i] to output. All three spans must have the same size.
void applyWindow(std::span<const float> window, std::span<const float> input, std::span<float> output) noexcept;

/// Sum of the window's samples: a sine of amplitude A shows as a peak of A * sum / 2 in an FFT.
[[nodiscard]] double coherentGain(std::span<const float> window) noexcept;

}  // namespace muffledduck::dsp
