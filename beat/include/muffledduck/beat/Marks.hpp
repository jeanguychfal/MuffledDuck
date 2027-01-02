#pragma once

#include "muffledduck/beat/Beats.hpp"

#include <optional>
#include <span>
#include <vector>

namespace muffledduck::beat {

// Pure, any thread. Seconds of the edited sound (ADR 0022).

/// The beats that marks made by hand give.
struct MarkedBeats {
    /// The marks and their counts, from 0, on an even line, steady. period 0: a single mark, no beat found. A single
    /// mark on a found beat: the found grid, its beats all moved so that one is on the mark, steady as it was.
    Grid grid;
    std::optional<double> unsure;  ///< The middle of the earliest gap whose count is not sure.
    /// Where a mark helps most. Empty: a single mark, or nowhere since the marks reach the ends.
    std::optional<double> next;
    double apart = 0;                 ///< The largest distance of a mark from its line.
    double slowest = 0, fastest = 0;  ///< Beats a minute between two marks next to each other, as linesPerMinute.
    /// Not steady: the marks and the found beats that hold (ADR 0024). Counts as `grid`. linesAcross(known) is drawn.
    Grid known;
};

/// `marks` increase and are not empty; one that comes less than 0.15 s after the last one kept, as a cut can leave
/// them, is left out of everything. `found`: null without a clear beat. `likely`: the period that two marks alone
/// should come near to: that of the reference at the tempo of the track, or 0.6.
/// `neighbor`: `likely` is the period of the section beside. The nearest two marks are then the number of beats that
/// brings the period nearest to it, in octaves, instead of one; sure only up to 4 beats.
/// Throws std::invalid_argument: no mark, marks out of order, likely <= 0.
[[nodiscard]] MarkedBeats beatsOfMarks(std::span<const double> marks, const Grid* found, double likely,
                                       double soundSeconds, bool neighbor = false);

/// The lines from the start of the sound to its end, with a line halfway as linesOf has them: even for a steady grid,
/// otherwise those of linesOf, even before the first and after the last. None for a period of 0.
[[nodiscard]] std::vector<double> linesAcross(const Grid& grid, double soundSeconds);

}  // namespace muffledduck::beat
