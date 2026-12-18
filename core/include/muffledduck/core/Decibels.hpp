#pragma once

#include <cmath>

namespace muffledduck::core {

inline constexpr float kMinusInfinityDb = -100.0f;

/// Converts decibels to linear gain. Anything at or below kMinusInfinityDb is silence.
[[nodiscard]] inline float dbToGain(float db) noexcept {
    return db <= kMinusInfinityDb ? 0.0f : std::pow(10.0f, db / 20.0f);
}

/// Converts linear gain to decibels, clamped to kMinusInfinityDb.
[[nodiscard]] inline float gainToDb(float gain) noexcept {
    return gain <= 0.0f ? kMinusInfinityDb : std::fmax(20.0f * std::log10(gain), kMinusInfinityDb);
}

}  // namespace muffledduck::core
