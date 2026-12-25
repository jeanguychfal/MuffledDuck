#include "GainLayer.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <numbers>

namespace muffledduck::edit {

GainLayer::GainLayer(core::ISampleSource& below, std::span<const Gain> gains, std::uint64_t rampFrames)
    : m_below(below), m_rampFrames(rampFrames) {
    m_parts.reserve(gains.size());
    for (const Gain& gain : gains) {
        m_parts.push_back({gain.range, std::pow(10.0, static_cast<double>(gain.db) / 20.0)});
    }
}

void GainLayer::read(std::uint64_t first, std::span<float> out) {
    m_below.read(first, out);
    const std::uint64_t end = first + out.size();
    const std::uint64_t length = numFrames();
    // The first part that ends after `first`, by bisection.
    auto part = std::upper_bound(m_parts.begin(), m_parts.end(), first,
                                 [](std::uint64_t frame, const Part& other) { return frame < other.range.end; });
    for (; part != m_parts.end() && part->range.first < end; ++part) {
        const FrameRange range = part->range;
        const double ramp =
            std::min(static_cast<double>(m_rampFrames), static_cast<double>(range.end - range.first) / 2.0);
        const std::uint64_t to = std::min(end, range.end);
        for (std::uint64_t n = std::max(first, range.first); n < to; ++n) {
            double u = 1.0;
            if (range.first > 0) {
                u = std::min(u, (static_cast<double>(n - range.first) + 0.5) / ramp);
            }
            if (range.end < length) {
                u = std::min(u, (static_cast<double>(range.end - 1 - n) + 0.5) / ramp);
            }
            const double gain = 1.0 + (part->gain - 1.0) * (0.5 - 0.5 * std::cos(std::numbers::pi * u));
            float& sample = out[static_cast<std::size_t>(n - first)];
            sample = static_cast<float>(static_cast<double>(sample) * gain);
        }
    }
}

}  // namespace muffledduck::edit
