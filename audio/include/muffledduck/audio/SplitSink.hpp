#pragma once

#include "muffledduck/audio/IAudioSink.hpp"

#include <span>

namespace muffledduck::audio {

/// Sends one source to two sinks, in order. Does not own them; both must outlive the source.
class SplitSink final : public IAudioSink {
public:
    explicit SplitSink(IAudioSink& first, IAudioSink* second = nullptr) noexcept : m_first(first), m_second(second) {}

    void prepare(double sampleRate) override {
        m_first.prepare(sampleRate);
        if (m_second != nullptr) {
            m_second->prepare(sampleRate);
        }
    }

    void onAudio(std::span<const float> mono) noexcept override {
        m_first.onAudio(mono);
        if (m_second != nullptr) {
            m_second->onAudio(mono);
        }
    }

private:
    IAudioSink& m_first;
    IAudioSink* m_second;
};

}  // namespace muffledduck::audio
