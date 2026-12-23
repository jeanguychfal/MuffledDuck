#include "TrimLayer.hpp"

#include <algorithm>
#include <cstddef>

namespace muffledduck::edit {

TrimLayer::TrimLayer(core::ISampleSource& below, FrameRange kept, std::uint64_t fadeFrames) noexcept
    : m_below(below),
      m_kept(kept),
      m_fadeFrames(fadeFrames),
      m_fadeStart(kept.first > 0),
      m_fadeEnd(kept.end < below.numFrames()) {}

void TrimLayer::read(std::uint64_t first, std::span<float> out) {
    m_below.read(m_kept.first + first, out);
    const std::uint64_t end = first + out.size();
    const float fadeFrames = static_cast<float>(m_fadeFrames);
    if (m_fadeStart) {
        for (std::uint64_t n = first; n < std::min(end, m_fadeFrames); ++n) {
            out[static_cast<std::size_t>(n - first)] *= static_cast<float>(n) / fadeFrames;
        }
    }
    if (m_fadeEnd) {
        const std::uint64_t length = numFrames();
        for (std::uint64_t n = std::max(first, length - m_fadeFrames); n < end; ++n) {
            out[static_cast<std::size_t>(n - first)] *= static_cast<float>(length - 1 - n) / fadeFrames;
        }
    }
}

}  // namespace muffledduck::edit
