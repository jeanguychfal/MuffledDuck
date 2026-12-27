#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/edit/Edit.hpp"

#include <array>
#include <cstdint>
#include <vector>

namespace muffledduck::edit {

/// The sound below with `copies` of a part right after it, one every `every` frames. What followed the part follows
/// the last copy. The joints are those of the table of ADR 0016: a blend where the two sides share 5 ms or more (no
/// gap, or a short one), else a fade of 5 ms on each side, added where they overlap, around exact silence. All copies
/// have the same joint: it is read at its first use and kept, as in CutLayer.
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

    struct Gains {
        double out = 0.0;  ///< Of what goes on from the part.
        double in = 0.0;   ///< Of what leads to the copy.
    };

    /// Where `out` ends and where `in` starts, counted from the start of a copy.
    struct Shares {
        std::int64_t outEnd = 0;
        std::int64_t inFirst = 0;
    };

    /// The sound without the joints.
    void readParts(std::uint64_t first, std::span<float> out);
    void keepJoint();
    /// Makes the patch of the frames [from, to), counted from the start of a copy.
    template <typename GainsAt>
    void keepPatch(Patch& patch, std::int64_t from, std::int64_t to, const Shares& shares, const GainsAt& gainsAt);
    /// to - from samples: below(origin + d) for d in [first, end), zero elsewhere.
    [[nodiscard]] std::vector<float> readShare(std::int64_t from, std::int64_t to, std::int64_t first, std::int64_t end,
                                               std::int64_t origin);

    core::ISampleSource& m_below;
    FrameRange m_part;
    std::uint32_t m_copies = 0;
    std::uint64_t m_every = 0;
    std::uint64_t m_fadeFrames = 0;  ///< h.
    std::uint64_t m_numFrames = 0;
    std::array<Patch, 2> m_joint;  ///< At most 2h frames in all. The second one only for two fades apart.
    bool m_jointKept = false;
};

}  // namespace muffledduck::edit
