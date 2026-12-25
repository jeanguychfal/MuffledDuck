#include "BeatLine.hpp"

#include "LeastSquares.hpp"

#include <algorithm>
#include <cmath>
#include <complex>
#include <cstddef>
#include <numbers>

namespace muffledduck::beat {
namespace {

constexpr std::size_t kFewest = 8;
constexpr double kDense = 0.5;  ///< Clear beats, of the beats between the first and the last.
constexpr std::size_t kSpans[] = {8, 16, 32, 64, 128, 1024};  ///< Beats on each side of the middle one.
constexpr int kRounds = 3;
constexpr double kNearLine = 0.02;  ///< Seconds, at least, for a beat to shape the line.
constexpr double kOnLine = 0.04;
constexpr double kOnLineShare = 0.85;

/// The line that most beats agree with, found without the count of the path, which may slip in a pause: begun with the
/// beats in the middle, and widened.
[[nodiscard]] Line commonLine(const std::vector<double>& times, double period) {
    Line line{period, 0.0};
    const std::size_t middle = times.size() / 2;
    bool begun = false;
    for (const std::size_t span : kSpans) {
        const std::size_t first = middle > span ? middle - span : 0;
        const std::size_t end = std::min(times.size(), middle + span + 1);
        if (!begun) {
            std::complex<double> phase = 0.0;
            for (std::size_t i = first; i < end; ++i) {
                phase += std::polar(1.0, 2.0 * std::numbers::pi * times[i] / line.slope);
            }
            line.at0 = std::arg(phase) / (2.0 * std::numbers::pi) * line.slope;
            begun = true;
        }
        for (int round = 0; round < kRounds; ++round) {
            std::vector<double> counts;
            std::vector<double> errors;
            for (std::size_t i = first; i < end; ++i) {
                counts.push_back(std::round((times[i] - line.at0) / line.slope));
                errors.push_back(std::fabs(times[i] - line.at0 - counts.back() * line.slope));
            }
            const double limit = std::max(kNearLine, 2.0 * median(errors));
            std::vector<double> weights;
            std::size_t near = 0;
            for (const double error : errors) {
                weights.push_back(error < limit ? 1.0 : 0.0);
                near += error < limit ? 1 : 0;
            }
            if (near < 4) {
                break;
            }
            const std::optional<Line> fitted =
                fitLine(counts, std::span<const double>(times).subspan(first, end - first), weights);
            if (!fitted.has_value() || fitted->slope <= 0.0) {
                break;
            }
            line = *fitted;
        }
    }
    return line;
}

}  // namespace

std::optional<Grid> gridOf(const std::vector<PathBeat>& path) {
    std::vector<std::size_t> clear;
    for (std::size_t i = 0; i < path.size(); ++i) {
        if (path[i].clear) {
            clear.push_back(i);
        }
    }
    if (clear.size() < kFewest) {
        return std::nullopt;
    }
    const std::size_t from = clear.front();
    const std::size_t length = clear.back() - from + 1;
    if (static_cast<double>(clear.size()) < kDense * static_cast<double>(length)) {
        return std::nullopt;
    }

    std::vector<double> times;
    std::vector<double> counts;  ///< Of the path.
    for (const std::size_t i : clear) {
        times.push_back(path[i].time);
        counts.push_back(static_cast<double>(i - from));
    }
    const std::size_t stride = std::min<std::size_t>(16, length / 2);
    std::vector<double> periods;
    for (std::size_t i = from; i + stride < from + length; ++i) {
        periods.push_back((path[i + stride].time - path[i].time) / static_cast<double>(stride));
    }
    const Line line = commonLine(times, median(periods));

    Grid grid;
    std::vector<double> lineCounts;
    bool inOrder = true;
    for (const double time : times) {
        const double count = std::round((time - line.at0) / line.slope);
        if (std::fabs(time - line.at0 - count * line.slope) < kOnLine) {
            inOrder = inOrder && (grid.beats.empty() || count > lineCounts.back());
            lineCounts.push_back(count);
            grid.beats.push_back({time, count});
        }
    }
    grid.steady = inOrder && !grid.beats.empty() &&
                  static_cast<double>(grid.beats.size()) >= kOnLineShare * static_cast<double>(times.size());
    if (grid.steady) {
        const double base = lineCounts.front();
        for (Beat& beat : grid.beats) {
            beat.count -= base;
        }
        grid.first = line.at0 + base * line.slope;
        grid.period = line.slope;
        return grid;
    }

    // The count of the path, which follows a player who speeds up.
    const std::optional<Line> average = fitLine(counts, times, std::vector<double>(times.size(), 1.0));
    if (!average.has_value()) {
        return std::nullopt;
    }
    grid.first = average->at0;
    grid.period = average->slope;
    grid.beats.clear();
    for (std::size_t i = 0; i < times.size(); ++i) {
        grid.beats.push_back({times[i], counts[i]});
    }
    return grid;
}

}  // namespace muffledduck::beat
