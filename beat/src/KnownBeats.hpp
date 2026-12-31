#pragma once

#include "muffledduck/beat/Beats.hpp"

#include <cmath>
#include <vector>

namespace muffledduck::beat {

/// The known beats of a grid (ADR 0024): the clear beats, or for a steady one a beat at each count of its line, from the
/// first clear beat to the last.
[[nodiscard]] inline std::vector<Beat> knownBeatsOf(const Grid& grid) {
    if (!grid.steady || !(grid.period > 0.0) || grid.beats.empty()) {
        return grid.beats;
    }
    std::vector<Beat> beats;
    const long long last = std::llround(grid.beats.back().count);
    for (long long count = std::llround(grid.beats.front().count); count <= last; ++count) {
        beats.push_back({grid.first + grid.period * static_cast<double>(count), static_cast<double>(count)});
    }
    return beats;
}

}  // namespace muffledduck::beat
