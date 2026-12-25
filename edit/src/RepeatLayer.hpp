#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/edit/Edit.hpp"

#include <array>
#include <cstdint>
#include <vector>

namespace muffledduck::edit {

/// The sound below with `copies` of a part right after it, one every `every` frames. What followed the part follows
/// the last copy. The joints are those of the table of ADR 0016: a blend without a gap, else short fades around exact
/// silence. All copies have the same joint: it is read at its first use and kept, as in CutLayer.
class RepeatLayer final : public core::ISampleSource {
public:
    /// `part` is inside `below`, longer than fadeFrames and at most `every` long. `below` outlives the layer.
    RepeatLayer(core::ISampleSource& below, FrameRange part, std::uint32_t copies, std::uint64_t every,
                std::uint64_t fadeFrames);

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_numFrames; }
    void read(std::uint64_t first, std::span<float> out) override;

private:
    /// Samples that replace those at the same distance before the start of each copy.
    struct Patch {
        std::uint64_t lead = 0;  ///< Frames from the first sample of the patch to the start of the copy.
        std::vector<float> samples;
    };

    /// The sound without the joints.
    void readParts(std::uint64_t first, std::span<float> out);
    void keepJoint();
    /// The part fades to 0 in its last fadeFrames, which end `gap` frames before the copy.
    void keepFadeOfThePart(std::uint64_t gap);
    void keepBlend();
    void keepEdges(std::uint64_t gap);

    core::ISampleSource& m_below;
    FrameRange m_part;
    std::uint32_t m_copies = 0;
    std::uint64_t m_every = 0;
    std::uint64_t m_fadeFrames = 0;  ///< h.
    std::uint64_t m_numFrames = 0;
    std::array<Patch, 2> m_joint;  ///< At most 2h frames in all. The second one only with a gap.
    bool m_jointKept = false;
};

}  // namespace muffledduck::edit
