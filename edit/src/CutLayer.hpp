#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/edit/EditSession.hpp"

#include <vector>

namespace muffledduck::edit {

/// The sound below without a part of its middle. The two sides are blended over k frames on each side of the joint,
/// with the removed sound, so the length is exactly what is left. k is fadeFrames, or less near an end.
/// The blend is read at its first use and kept: without it, a joint made of two joints of the layer below, and so on
/// down the layers, would read the lowest one twice as often with each layer.
class CutLayer final : public core::ISampleSource {
public:
    /// `removed` touches neither end of `below`, which outlives the layer.
    CutLayer(core::ISampleSource& below, FrameRange removed, std::uint64_t fadeFrames);

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_numFrames; }
    void read(std::uint64_t first, std::span<float> out) override;

private:
    void keepBlend();

    core::ISampleSource& m_below;
    std::uint64_t m_joint = 0;      ///< The first frame after the cut.
    std::uint64_t m_gap = 0;        ///< Removed frames.
    std::uint64_t m_halfBlend = 0;  ///< k.
    std::uint64_t m_numFrames = 0;
    std::vector<float> m_blend;  ///< The 2k frames around the joint.
    bool m_blendKept = false;
};

}  // namespace muffledduck::edit
