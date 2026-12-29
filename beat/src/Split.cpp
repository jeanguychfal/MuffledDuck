#include "muffledduck/beat/Split.hpp"

#include "LeastSquares.hpp"

#include <algorithm>
#include <cmath>
#include <limits>
#include <vector>

namespace muffledduck::beat {
namespace {

constexpr std::size_t kLeastMarks = 3;  ///< On each side, the mark of the split included.
constexpr double kBetterBy = 3.0;       ///< A half names a place to many a player who only wavers (ADR 0023).
constexpr double kOnOneLine = 0.001;    ///< Seconds: marks this near to one line need no other.

/// The largest distance of a mark from the line through `times` at `counts`. Empty: all are on one count.
[[nodiscard]] std::optional<double> apartOf(std::span<const double> counts, std::span<const double> times,
                                            std::span<const double> weights) {
    const std::optional<Line> line = fitLine(counts, times, weights);
    if (!line.has_value()) {
        return std::nullopt;
    }
    double apart = 0.0;
    for (std::size_t i = 0; i < counts.size(); ++i) {
        apart = std::max(apart, std::fabs(times[i] - line->at0 - line->slope * counts[i]));
    }
    return apart;
}

}  // namespace

std::optional<std::size_t> whereToSplit(std::span<const Beat> marks) {
    if (marks.size() < 2 * kLeastMarks - 1) {
        return std::nullopt;
    }
    std::vector<double> counts;
    std::vector<double> times;
    for (const Beat& mark : marks) {
        counts.push_back(mark.count);
        times.push_back(mark.time);
    }
    const std::vector<double> weights(marks.size(), 1.0);
    const std::optional<double> one = apartOf(counts, times, weights);
    if (!one.has_value() || *one <= kOnOneLine) {
        return std::nullopt;
    }
    std::optional<std::size_t> best;
    double least = std::numeric_limits<double>::infinity();
    const std::span<const double> x = counts;
    const std::span<const double> y = times;
    const std::span<const double> w = weights;
    for (std::size_t i = kLeastMarks - 1; i + kLeastMarks <= marks.size(); ++i) {
        const std::size_t after = marks.size() - i;
        const std::optional<double> before = apartOf(x.first(i + 1), y.first(i + 1), w.first(i + 1));
        const std::optional<double> behind = apartOf(x.last(after), y.last(after), w.last(after));
        if (before.has_value() && behind.has_value() && std::max(*before, *behind) < least) {
            least = std::max(*before, *behind);
            best = i;
        }
    }
    return least <= *one / kBetterBy ? best : std::nullopt;
}

}  // namespace muffledduck::beat
