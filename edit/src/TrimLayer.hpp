#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/edit/EditSession.hpp"

namespace muffledduck::edit {

/// The kept part of the sound below. A new start or end, one that was not already an end of the sound below, is faded
/// over fadeFrames. Also a cut that touches an end: it keeps the rest.
class TrimLayer final : public core::ISampleSource {
public:
    /// `kept` is inside `below` and at least fadeFrames long. `below` outlives the layer.
    TrimLayer(core::ISampleSource& below, FrameRange kept, std::uint64_t fadeFrames) noexcept;

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_kept.end - m_kept.first; }
    void read(std::uint64_t first, std::span<float> out) override;

private:
    core::ISampleSource& m_below;
    FrameRange m_kept;
    std::uint64_t m_fadeFrames = 0;
    bool m_fadeStart = false;
    bool m_fadeEnd = false;
};

}  // namespace muffledduck::edit
