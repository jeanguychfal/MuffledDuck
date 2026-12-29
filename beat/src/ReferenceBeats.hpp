#pragma once

#include "muffledduck/beat/Match.hpp"

#include <algorithm>
#include <cstddef>
#include <vector>

namespace muffledduck::beat {

inline constexpr double kAsRecorded = 10000.0;  ///< 100%.

/// The beats of the reference as heard: the count at a time and the time of a count, along its line outside them.
class ReferenceBeats {
public:
    ReferenceBeats(const Grid& grid, const Placed& placed) : m_period(grid.period * kAsRecorded / placed.tempo) {
        for (const Beat& beat : grid.beats) {
            m_times.push_back(placed.start + beat.time * kAsRecorded / placed.tempo);
            m_counts.push_back(beat.count);
        }
    }

    [[nodiscard]] double period() const noexcept { return m_period; }
    [[nodiscard]] double first() const noexcept { return m_times.front(); }
    [[nodiscard]] double last() const noexcept { return m_times.back(); }
    [[nodiscard]] double countAt(double time) const { return between(m_times, m_counts, time, 1.0 / m_period); }
    [[nodiscard]] double timeOf(double count) const { return between(m_counts, m_times, count, m_period); }

private:
    [[nodiscard]] static double between(const std::vector<double>& from, const std::vector<double>& to, double x,
                                        double outside) {
        if (x <= from.front()) {
            return to.front() + (x - from.front()) * outside;
        }
        if (x >= from.back()) {
            return to.back() + (x - from.back()) * outside;
        }
        const std::size_t next = static_cast<std::size_t>(std::upper_bound(from.begin(), from.end(), x) - from.begin());
        const double share = (x - from[next - 1]) / (from[next] - from[next - 1]);
        return to[next - 1] + share * (to[next] - to[next - 1]);
    }

    double m_period;
    std::vector<double> m_times;
    std::vector<double> m_counts;
};

}  // namespace muffledduck::beat
