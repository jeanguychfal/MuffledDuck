#include "FadeLayer.hpp"

#include <algorithm>
#include <cstddef>

namespace muffledduck::edit {

FadeLayer::FadeLayer(core::ISampleSource& below, FrameRange faded, Direction direction,
                     std::uint64_t fadeFrames) noexcept
    : m_below(below),
      m_faded(faded),
      m_direction(direction),
      m_fadeFrames(fadeFrames),
      m_join(direction == Direction::In ? faded.first > 0 : faded.end < below.numFrames()) {}

void FadeLayer::read(std::uint64_t first, std::span<float> out) {
    m_below.read(first, out);
    const std::uint64_t from = std::max(first, m_faded.first);
    const std::uint64_t to = std::min(first + out.size(), m_faded.end);
    const double last = static_cast<double>(m_faded.end - m_faded.first - 1);
    for (std::uint64_t n = from; n < to; ++n) {
        // Frames from the silent end: a fade out is the mirror of a fade in.
        const std::uint64_t i = m_direction == Direction::In ? n - m_faded.first : m_faded.end - 1 - n;
        const double x = static_cast<double>(i) / last;
        double gain = x * x;
        if (m_join && i < m_fadeFrames) {
            gain += (1.0 - gain) * (1.0 - static_cast<double>(i) / static_cast<double>(m_fadeFrames));
        }
        float& sample = out[static_cast<std::size_t>(n - first)];
        sample = static_cast<float>(static_cast<double>(sample) * gain);
    }
}

}  // namespace muffledduck::edit
