#pragma once

#include <cstddef>

namespace muffledduck::core {

/// The sum of a[i] * b[i], added in 8 separate sums, so that the compiler can use the processor's vectors (ADR 0011).
[[nodiscard]] inline float dotProduct(const float* a, const float* b, std::size_t size) noexcept {
    float sums[8] = {};
    std::size_t i = 0;
    for (; i + 8 <= size; i += 8) {
        for (std::size_t k = 0; k < 8; ++k) {
            sums[k] += a[i + k] * b[i + k];
        }
    }
    float total = 0.0f;
    for (const float sum : sums) {
        total += sum;
    }
    for (; i < size; ++i) {
        total += a[i] * b[i];
    }
    return total;
}

}  // namespace muffledduck::core
