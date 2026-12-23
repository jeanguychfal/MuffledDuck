#pragma once

#include <cstddef>
#include <span>

namespace muffledduck::audio {

/// Produces the stereo sound that an audio output plays.
class IAudioRenderer {
public:
    virtual ~IAudioRenderer() = default;

    /// Control thread, while render() does not run. May allocate.
    virtual void prepare(double sampleRate, std::size_t maxFrames) = 0;

    /// Audio thread. Fills all of it, interleaved. No allocation, lock or log. Any size: works in blocks of maxFrames.
    virtual void render(std::span<float> stereo) noexcept = 0;
};

}  // namespace muffledduck::audio
