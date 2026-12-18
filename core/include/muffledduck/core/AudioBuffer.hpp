#pragma once

#include "muffledduck/core/AudioBufferView.hpp"

#include <cassert>
#include <cstddef>
#include <span>
#include <vector>

namespace muffledduck::core {

/// Owning planar float buffer. Allocates on construction/resize only:
/// create it outside the audio thread and hand view() to processors.
class AudioBuffer {
public:
    AudioBuffer() = default;
    AudioBuffer(std::size_t numChannels, std::size_t numFrames);

    void resize(std::size_t numChannels, std::size_t numFrames);
    void clear() noexcept;

    [[nodiscard]] std::size_t numChannels() const noexcept { return data_.size(); }
    [[nodiscard]] std::size_t numFrames() const noexcept { return numFrames_; }

    [[nodiscard]] std::span<float> channel(std::size_t index) noexcept {
        assert(index < data_.size());
        return data_[index];
    }
    [[nodiscard]] std::span<const float> channel(std::size_t index) const noexcept {
        assert(index < data_.size());
        return data_[index];
    }

    [[nodiscard]] AudioBufferView view() noexcept;
    /// View over the first `numFrames` frames (must be <= numFrames()).
    [[nodiscard]] AudioBufferView view(std::size_t numFrames) noexcept;

private:
    std::vector<std::vector<float>> data_;
    std::vector<float*> pointers_;
    std::size_t numFrames_ = 0;
};

}  // namespace muffledduck::core
