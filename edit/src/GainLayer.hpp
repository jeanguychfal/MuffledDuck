#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/edit/Edit.hpp"

#include <cstdint>
#include <span>
#include <vector>

namespace muffledduck::edit {

/// Parts of the sound below, each louder or softer (ADR 0017). Inside each end of a part, the gain goes from 1 to its
/// value on a half cosine, over rampFrames or half the part; there is no ramp at the first and last frame of the sound.
class GainLayer final : public core::ISampleSource {
public:
    /// `gains` are inside `below`, not empty, in order, and none over another. `below` outlives the layer.
    GainLayer(core::ISampleSource& below, std::span<const Gain> gains, std::uint64_t rampFrames);

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_below.numFrames(); }
    void read(std::uint64_t first, std::span<float> out) override;

private:
    struct Part {
        FrameRange range;
        double gain = 1.0;  ///< Linear.
    };

    core::ISampleSource& m_below;
    std::vector<Part> m_parts;
    std::uint64_t m_rampFrames = 0;
};

}  // namespace muffledduck::edit
