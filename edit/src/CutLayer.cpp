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
      m_blend(static_cast<std::size_t>(2 * m_halfBlend)) {}

void CutLayer::keepBlend() {
    const std::uint64_t blendFirst = m_joint - m_halfBlend;
    std::vector<float> later(m_blend.size());
    m_below.read(blendFirst, m_blend);
    m_below.read(blendFirst + m_gap, later);
    const double length = static_cast<double>(m_blend.size());
    for (std::size_t i = 0; i < m_blend.size(); ++i) {
        const double w = (static_cast<double>(i) + 0.5) / length;
        m_blend[i] =
            static_cast<float>((1.0 - w) * static_cast<double>(m_blend[i]) + w * static_cast<double>(later[i]));
    }
    m_blendKept = true;  // only now: a read that threw is tried again
}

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
        if (!m_blendKept) {
            keepBlend();
        }
        std::copy_n(m_blend.begin() + static_cast<std::ptrdiff_t>(from - blendFirst), to - from,
                    out.begin() + static_cast<std::ptrdiff_t>(from - first));
    }

    const std::uint64_t after = std::max(first, blendEnd);
    if (after < end) {
        m_below.read(after + m_gap, out.subspan(static_cast<std::size_t>(after - first)));
    }
}

}  // namespace muffledduck::edit
