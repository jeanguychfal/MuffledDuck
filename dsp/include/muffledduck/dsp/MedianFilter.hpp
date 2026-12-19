#pragma once

#include <algorithm>
#include <array>
#include <cstddef>

namespace muffledduck::dsp {

/// Running median of the last `length` values (length <= kMaxLength). No allocation.
/// A median ignores single outliers (one octave jump, one bad frame) that a mean would smear in.
class MedianFilter {
public:
    static constexpr std::size_t kMaxLength = 31;

    explicit MedianFilter(std::size_t length = 5) noexcept { setLength(length); }

    void setLength(std::size_t length) noexcept {
        m_length = std::clamp<std::size_t>(length, 1, kMaxLength);
        clear();
    }
    void clear() noexcept {
        m_count = 0;
        m_next = 0;
    }
    void push(float value) noexcept {
        m_values[m_next] = value;
        m_next = (m_next + 1) % m_length;
        m_count = std::min(m_count + 1, m_length);
    }
    [[nodiscard]] std::size_t size() const noexcept { return m_count; }
    [[nodiscard]] bool empty() const noexcept { return m_count == 0; }

    /// Median of the values held (mean of the two middle ones for an even count). 0 when empty.
    [[nodiscard]] float median() const noexcept {
        if (m_count == 0) {
            return 0.0f;
        }
        std::array<float, kMaxLength> sorted{};
        std::copy_n(m_values.begin(), m_count, sorted.begin());
        std::sort(sorted.begin(), sorted.begin() + static_cast<std::ptrdiff_t>(m_count));
        const std::size_t middle = m_count / 2;
        if (m_count % 2 == 1) {
            return sorted[middle];
        }
        return 0.5f * (sorted[middle - 1] + sorted[middle]);
    }

private:
    std::array<float, kMaxLength> m_values{};
    std::size_t m_length = 5;
    std::size_t m_count = 0;
    std::size_t m_next = 0;
};

}  // namespace muffledduck::dsp
