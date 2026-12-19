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

    [[nodiscard]] std::size_t numChannels() const noexcept { return m_data.size(); }
    [[nodiscard]] std::size_t numFrames() const noexcept { return m_numFrames; }

    [[nodiscard]] std::span<float> channel(std::size_t index) noexcept {
        assert(index < m_data.size());
        return m_data[index];
    }
    [[nodiscard]] std::span<const float> channel(std::size_t index) const noexcept {
        assert(index < m_data.size());
        return m_data[index];
    }

    [[nodiscard]] AudioBufferView view() noexcept;
    /// View over the first `numFrames` frames (must be <= numFrames()).
    [[nodiscard]] AudioBufferView view(std::size_t numFrames) noexcept;

private:
    std::vector<std::vector<float>> m_data;
    std::vector<float*> m_pointers;
    std::size_t m_numFrames = 0;
};

}  // namespace muffledduck::core
