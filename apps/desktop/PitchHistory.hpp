#pragma once

#include <algorithm>
#include <cstddef>
#include <vector>

namespace muffledduck::desktop {

/// The last N tuner readings, for the pitch-over-time strip. UI-side storage only, no DSP.
class PitchHistory {
public:
    explicit PitchHistory(std::size_t capacity) : m_times(capacity), m_values(capacity) {}

    void add(double timeSeconds, double value) {
        if (m_count == m_times.size()) {
            std::rotate(m_times.begin(), m_times.begin() + 1, m_times.end());
            std::rotate(m_values.begin(), m_values.begin() + 1, m_values.end());
            --m_count;
        }
        m_times[m_count] = timeSeconds;
        m_values[m_count] = value;
        ++m_count;
    }
    void clear() { m_count = 0; }

    [[nodiscard]] const double* times() const { return m_times.data(); }
    [[nodiscard]] const double* values() const { return m_values.data(); }
    [[nodiscard]] int size() const { return static_cast<int>(m_count); }

private:
    std::vector<double> m_times;
    std::vector<double> m_values;  ///< NaN = no pitch (breaks the line)
    std::size_t m_count = 0;
};

}  // namespace muffledduck::desktop
