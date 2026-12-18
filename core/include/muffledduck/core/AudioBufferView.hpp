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
        : channels_(channels), numChannels_(numChannels), numFrames_(numFrames) {}

    [[nodiscard]] std::size_t numChannels() const noexcept { return numChannels_; }
    [[nodiscard]] std::size_t numFrames() const noexcept { return numFrames_; }

    [[nodiscard]] std::span<float> channel(std::size_t index) const noexcept {
        assert(index < numChannels_);
        return {channels_[index], numFrames_};
    }

private:
    float* const* channels_;
    std::size_t numChannels_;
    std::size_t numFrames_;
};

}  // namespace muffledduck::core
