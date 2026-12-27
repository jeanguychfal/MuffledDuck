#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <span>

namespace muffledduck::tempo {

/// std::llround() gives `long long`, which is not std::int64_t everywhere.
[[nodiscard]] inline std::int64_t roundToFrames(double frames) noexcept {
    return static_cast<std::int64_t>(std::llround(frames));
}

/// The frames [first, first + out.size()) of the sound, with silence outside it. Throws what the sound throws.
inline void readPadded(core::ISampleSource& sound, std::int64_t first, std::span<float> out) {
    std::fill(out.begin(), out.end(), 0.0f);
    const std::int64_t size = static_cast<std::int64_t>(out.size());
    const std::int64_t from = std::max<std::int64_t>(0, first);
    const std::int64_t to = std::min(first + size, static_cast<std::int64_t>(sound.numFrames()));
    if (to > from) {
        sound.read(static_cast<std::uint64_t>(from),
                   out.subspan(static_cast<std::size_t>(from - first), static_cast<std::size_t>(to - from)));
    }
}

/// In 8 separate sums, so that the compiler can use the processor's vectors (ADR 0011).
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

[[nodiscard]] inline std::int64_t floorDivide(std::int64_t value, std::int64_t divisor) noexcept {
    const std::int64_t quotient = value / divisor;
    return value % divisor < 0 ? quotient - 1 : quotient;
}

}  // namespace muffledduck::tempo
