#pragma once

#include <cassert>
#include <cstddef>
#include <span>

namespace muffledduck::core {

/// Non-owning view over planar (one array per channel) float audio.
/// Cheap to copy; safe to use on the real-time audio thread.
class AudioBufferView {
public:
    AudioBufferView(float* const* channels, std::size_t numChannels, std::size_t numFrames) noexcept
        : m_channels(channels), m_numChannels(numChannels), m_numFrames(numFrames) {}

    [[nodiscard]] std::size_t numChannels() const noexcept { return m_numChannels; }
    [[nodiscard]] std::size_t numFrames() const noexcept { return m_numFrames; }

    [[nodiscard]] std::span<float> channel(std::size_t index) const noexcept {
        assert(index < m_numChannels);
        return {m_channels[index], m_numFrames};
    }

private:
    float* const* m_channels;
    std::size_t m_numChannels;
    std::size_t m_numFrames;
};

}  // namespace muffledduck::core
