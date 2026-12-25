#pragma once

#include <cstddef>
#include <span>
#include <vector>

namespace muffledduck::beat {

// Steps 3 and 4 of ADR 0019, Beats. `period` is in values of the rises.

/// The values at which the beats of the best path are.
[[nodiscard]] std::vector<std::size_t> bestPath(std::span<const float> evened, double period);

struct PathBeat {
    double time = 0;  ///< Seconds: where the rise passes a quarter of its largest value.
    bool clear = false;
};

[[nodiscard]] PathBeat beatAt(std::span<const float> rises, std::span<const float> evened, std::size_t at);

/// How strong it is halfway between the beats of the path, 1 is as on them.
[[nodiscard]] double betweenOf(std::span<const float> evened, const std::vector<std::size_t>& path);

}  // namespace muffledduck::beat
