#pragma once

#include "muffledduck/audio/IAudioSink.hpp"

#include <string>
#include <string_view>

namespace muffledduck::audio {

/// Something that produces audio over time: a microphone (miniaudio on desktop, Oboe on Android),
/// a WAV file played back at real-time speed, or a synthetic test signal.
/// The engine only knows this interface, so every input works the same way.
class IAudioSource {
public:
    virtual ~IAudioSource() = default;

    /// Opens the input, calls sink.prepare(sampleRate()), then starts delivering audio to
    /// sink.onAudio() on the source's own thread. Returns false if the input could not be opened.
    /// The sink must outlive the source, or stop() must be called first.
    virtual bool start(IAudioSink& sink) = 0;
    /// Stops delivering audio. After stop() returns, onAudio() is no longer called. Safe to repeat.
    virtual void stop() = 0;

    [[nodiscard]] virtual bool isRunning() const noexcept = 0;
    /// The actual rate (valid after a successful start()).
    [[nodiscard]] virtual double sampleRate() const noexcept = 0;
    [[nodiscard]] virtual std::string_view name() const noexcept = 0;
    /// Why the last start() failed (empty if it did not fail or the source cannot say).
    [[nodiscard]] virtual std::string lastError() const { return {}; }
};

}  // namespace muffledduck::audio
