#pragma once

#include "muffledduck/beat/Beats.hpp"

#include <optional>
#include <span>
#include <vector>

namespace muffledduck::beat {

// Pure, any thread. Seconds of the edited sound (ADR 0022).

/// The beats that marks made by hand give.
struct MarkedBeats {
    /// Steady; beats: the marks and their counts, from 0. period 0: a single mark, no beat found. A single mark on a
    /// found beat: the found grid, moved, so that `match` can take it.
    Grid grid;
    std::optional<double> unsure;     ///< The middle of the first gap, as counted, whose count is not sure.
    std::optional<double> next;       ///< Where a mark helps most. Empty: nowhere, the marks reach the ends.
    double apart = 0;                 ///< The largest distance of a mark from its line.
    double slowest = 0, fastest = 0;  ///< Beats a minute between two marks next to each other, as linesPerMinute.
};

/// `marks` increase and are not empty. `found`: null without a clear beat. `likely`: the period that two marks alone
/// should come near to: that of the reference at the tempo of the track, or 0.6.
/// Throws std::invalid_argument: no mark, marks out of order, likely <= 0.
[[nodiscard]] MarkedBeats beatsOfMarks(std::span<const double> marks, const Grid* found, double likely,
                                       double soundSeconds);

/// The lines of a steady grid from the start of the sound to its end, with a line halfway as linesOf has them. None
/// for a period of 0.
[[nodiscard]] std::vector<double> linesAcross(const Grid& grid, double soundSeconds);

}  // namespace muffledduck::beat
