#pragma once

#include "muffledduck/beat/Beats.hpp"

#include <cstddef>
#include <cstdint>
#include <optional>

namespace muffledduck::beat {

// Pure.

/// The beats of a track, and how it is heard now.
struct Placed {
    const Beats& beats;
    std::uint32_t tempo = 10000;  ///< Hundredths of a percent.
    double start = 0;             ///< Seconds on the time line.
};

struct Matched {
    std::uint32_t tempo = 10000;
    double start = 0;
    double apart = 0;               ///< Seconds: the largest distance between the beats, averaged over 9.
    std::size_t referenceGrid = 0;  ///< Those used, in Beats::grids.
    std::size_t trackGrid = 0;
    double count = 1;  ///< Beats of the reference for one of the track: a power of 2.
};

/// The tempo and start that put the beats of `track` on those of `reference` (ADR 0019, Match).
/// Empty: not sure, or outside 70 to 150%.
[[nodiscard]] std::optional<Matched> match(const Placed& reference, const Placed& track);

}  // namespace muffledduck::beat
