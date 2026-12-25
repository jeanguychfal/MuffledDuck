#include "muffledduck/beat/Beats.hpp"

#include "BeatLine.hpp"
#include "BeatPath.hpp"
#include "Repetition.hpp"
#include "muffledduck/beat/Rises.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>

namespace muffledduck::beat {
namespace {

constexpr float kWeakest = 0.16f;  ///< Of the best strength, for a clear beat.
constexpr double kSlow = 1.2;      ///< Seconds: a longer period gets a line halfway too.

}  // namespace

Beats findBeats(std::span<const float> rises) {
    const std::vector<float> evened = evenOut(rises);
    Beats found;
    for (const Period& candidate : periodsOf(evened)) {
        const std::vector<std::size_t> path = bestPath(evened, candidate.values);
        std::vector<PathBeat> beats;
        for (const std::size_t at : path) {
            beats.push_back(beatAt(rises, evened, at));
        }
        std::optional<Grid> grid = gridOf(beats);
        if (!grid.has_value()) {
            continue;
        }
        grid->strength = static_cast<float>(candidate.strength);
        grid->between = static_cast<float>(betweenOf(evened, path));
        found.grids.push_back(std::move(*grid));
    }
    // The periods came the strongest first.
    if (found.grids.empty() || found.grids.front().strength < kWeakest) {
        found.grids.clear();
    }
    return found;
}

std::vector<double> linesOf(const Grid& grid) {
    std::vector<double> lines;
    if (grid.beats.empty()) {
        return lines;
    }
    if (grid.steady) {
        const long long last = std::llround(grid.beats.back().count);
        for (long long count = std::llround(grid.beats.front().count); count <= last; ++count) {
            lines.push_back(grid.first + grid.period * static_cast<double>(count));
        }
    } else {
        lines.push_back(grid.beats.front().time);
        for (std::size_t i = 1; i < grid.beats.size(); ++i) {
            const Beat& before = grid.beats[i - 1];
            const Beat& beat = grid.beats[i];
            const long long steps = std::max(1LL, std::llround(beat.count - before.count));
            for (long long step = 1; step <= steps; ++step) {
                const double share = static_cast<double>(step) / static_cast<double>(steps);
                lines.push_back(before.time + share * (beat.time - before.time));
            }
        }
    }
    if (grid.period <= kSlow) {
        return lines;
    }
    std::vector<double> halved{lines.front()};
    for (std::size_t i = 1; i < lines.size(); ++i) {
        halved.push_back(0.5 * (lines[i - 1] + lines[i]));
        halved.push_back(lines[i]);
    }
    return halved;
}

double linesPerMinute(const Grid& grid) noexcept {
    if (grid.period <= 0.0) {
        return 0.0;
    }
    return (grid.period > kSlow ? 120.0 : 60.0) / grid.period;
}

}  // namespace muffledduck::beat
