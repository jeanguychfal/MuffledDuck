#pragma once

#include <span>

namespace muffledduck::audio {

/// Receives mono audio from an IAudioSource.
class IAudioSink {
public:
    virtual ~IAudioSink() = default;

    /// Called by the source before the first onAudio(), from the thread that starts the source,
    /// once the real sample rate is known. May allocate.
    virtual void prepare(double sampleRate) = 0;

    /// Called on the source's audio thread. Real-time: no allocation, locks, I/O or logging.
    virtual void onAudio(std::span<const float> mono) noexcept = 0;
};

}  // namespace muffledduck::audio
