#pragma once

#include "muffledduck/beat/Match.hpp"

#include <cstddef>
#include <optional>

namespace muffledduck::beat {

struct Pair {
    std::size_t referenceGrid = 0;
    std::size_t trackGrid = 0;
};

/// The grids that match uses for these two. Empty: it is not sure of them.
[[nodiscard]] std::optional<Pair> gridsOf(const Placed& reference, const Placed& track);

/// match, where `firstMark` is the sound time of the first mark of a track from marks: the beat of its grid that goes
/// onto a line. Empty: not from marks.
[[nodiscard]] std::optional<Matched> matchFrom(const Placed& reference, const Placed& track,
                                               std::optional<double> firstMark, bool alongLines);

}  // namespace muffledduck::beat
