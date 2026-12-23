#include "CutLayer.hpp"

#include <algorithm>
#include <cstddef>

namespace muffledduck::edit {

CutLayer::CutLayer(core::ISampleSource& below, FrameRange removed, std::uint64_t fadeFrames)
    : m_below(below),
      m_joint(removed.first),
      m_gap(removed.end - removed.first),
      m_halfBlend(std::min({fadeFrames, removed.first, below.numFrames() - removed.end})),
      m_numFrames(below.numFrames() - m_gap),
      m_shifted(static_cast<std::size_t>(2 * m_halfBlend)) {}

void CutLayer::read(std::uint64_t first, std::span<float> out) {
    const std::uint64_t end = first + out.size();
    const std::uint64_t blendFirst = m_joint - m_halfBlend;
    const std::uint64_t blendEnd = m_joint + m_halfBlend;

    if (first < std::min(end, blendFirst)) {
        m_below.read(first, out.first(static_cast<std::size_t>(std::min(end, blendFirst) - first)));
    }

    const std::uint64_t from = std::max(first, blendFirst);
    const std::uint64_t to = std::min(end, blendEnd);
    if (from < to) {
        const std::span<float> blend =
            out.subspan(static_cast<std::size_t>(from - first), static_cast<std::size_t>(to - from));
        const std::span<float> later = std::span<float>(m_shifted).first(blend.size());
        m_below.read(from, blend);
        m_below.read(from + m_gap, later);
        const double length = static_cast<double>(2 * m_halfBlend);
        for (std::size_t i = 0; i < blend.size(); ++i) {
            const double w = (static_cast<double>(from - blendFirst + i) + 0.5) / length;
            blend[i] =
                static_cast<float>((1.0 - w) * static_cast<double>(blend[i]) + w * static_cast<double>(later[i]));
        }
    }

    const std::uint64_t after = std::max(first, blendEnd);
    if (after < end) {
        m_below.read(after + m_gap, out.subspan(static_cast<std::size_t>(after - first)));
    }
}

}  // namespace muffledduck::edit
