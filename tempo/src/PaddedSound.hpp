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

[[nodiscard]] inline std::int64_t floorDivide(std::int64_t value, std::int64_t divisor) noexcept {
    const std::int64_t quotient = value / divisor;
    return value % divisor < 0 ? quotient - 1 : quotient;
}

}  // namespace muffledduck::tempo
