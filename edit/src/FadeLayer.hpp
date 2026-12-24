#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/edit/EditSession.hpp"

namespace muffledduck::edit {

/// A fade in or out over a part of the sound below, of the shape x². When the silent end of the fade is not an end of
/// the sound, the fadeFrames next to it join the full level to the curve.
class FadeLayer final : public core::ISampleSource {
public:
    enum class Direction { In, Out };

    /// `faded` is inside `below`, at least 2 frames and at least fadeFrames long. `below` outlives the layer.
    FadeLayer(core::ISampleSource& below, FrameRange faded, Direction direction, std::uint64_t fadeFrames) noexcept;

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_below.numFrames(); }
    void read(std::uint64_t first, std::span<float> out) override;

private:
    core::ISampleSource& m_below;
    FrameRange m_faded;
    Direction m_direction = Direction::In;
    std::uint64_t m_fadeFrames = 0;
    bool m_join = false;
};

}  // namespace muffledduck::edit
