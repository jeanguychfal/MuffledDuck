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
    double shift = 0;  ///< Beats of the reference at count 0 of the track: beat c goes with shift + c * count.
};

/// The tempo and start that put the beats of `track` on those of `reference` (ADR 0019, Match).
/// Empty: not sure, or outside 70 to 150%.
///
/// `trackFromMarks`: the beats of `track` are those that marks made by hand give it (ADR 0022). The place then moves by
/// whole beats of the reference only, so that the first beat of the grid, the first mark, goes onto a line, the one
/// nearest to where it is heard now. Otherwise the step can be a half or a quarter of a beat, as the beats found in a
/// sound can be between those that are felt. Where the beats of the reference come from does not matter.
///
/// `alongLines`: the track is to be bent along the lines of the reference (ADR 0024, matchLines). Then beats far from one
/// line are no refusal, the place moves by whole beats only, and the start can be before 0:00.
[[nodiscard]] std::optional<Matched> match(const Placed& reference, const Placed& track, bool trackFromMarks = false,
                                           bool alongLines = false);

}  // namespace muffledduck::beat
