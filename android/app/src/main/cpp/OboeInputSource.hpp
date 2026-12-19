#pragma once

#include "muffledduck/audio/IAudioSource.hpp"

#include <oboe/Oboe.h>

#include <atomic>
#include <memory>
#include <mutex>
#include <string>

namespace muffledduck::android {

/// The Android microphone behind the portable IAudioSource interface: an Oboe input stream
/// (AAudio on Android 8.1+, OpenSL ES before), low-latency, mono float. The data callback only
/// forwards samples to the sink. If the input device changes (headset plugged in), the stream is
/// reopened on the new device.
class OboeInputSource final : public audio::IAudioSource,
                              public oboe::AudioStreamDataCallback,
                              public oboe::AudioStreamErrorCallback {
public:
    static constexpr int kPreferredSampleRate = 48000;

    OboeInputSource() = default;
    ~OboeInputSource() override;

    OboeInputSource(const OboeInputSource&) = delete;
    OboeInputSource& operator=(const OboeInputSource&) = delete;

    bool start(audio::IAudioSink& sink) override;
    void stop() override;
    [[nodiscard]] bool isRunning() const noexcept override { return m_running.load(); }
    [[nodiscard]] double sampleRate() const noexcept override { return m_sampleRate.load(); }
    [[nodiscard]] std::string_view name() const noexcept override { return "Microphone (Oboe)"; }
    [[nodiscard]] std::string lastError() const override;

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

private:
    bool openAndStartLocked();
    void closeLocked();

    mutable std::mutex m_mutex;  // guards the stream's lifecycle; never taken on the audio thread
    std::shared_ptr<oboe::AudioStream> m_stream;
    audio::IAudioSink* m_sink = nullptr;
    bool m_wanted = false;
    std::atomic<bool> m_running{false};
    std::atomic<double> m_sampleRate{0.0};
    std::string m_lastError;
};

}  // namespace muffledduck::android
