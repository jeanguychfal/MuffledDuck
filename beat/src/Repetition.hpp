#pragma once

#include <span>
#include <vector>

namespace muffledduck::beat {

// Steps 1 and 2 of ADR 0019, Beats.

/// The rises without their slow level, each stretch of 8 s at about the same height.
[[nodiscard]] std::vector<float> evenOut(std::span<const float> rises);

struct Period {
    double values = 0;  ///< Of the rises.
    double strength = 0;
};

/// The five periods at which the sound repeats most, the strongest first.
[[nodiscard]] std::vector<Period> periodsOf(std::span<const float> evened);

}  // namespace muffledduck::beat
