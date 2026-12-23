#pragma once

#include "muffledduck/bridge/IToneOutput.hpp"
#include "muffledduck/bridge/ToneRenderer.hpp"

#include <oboe/Oboe.h>

#include <memory>
#include <mutex>

namespace muffledduck::android {

/// The tone output on Android.
///
/// Its only job is to connect an Oboe output stream to a bridge::ToneRenderer:
/// the sound itself lives in the portable libraries and is tested on desktop.
class AudioEngine final : public bridge::IToneOutput,
                          public oboe::AudioStreamDataCallback,
                          public oboe::AudioStreamErrorCallback {
public:
    AudioEngine();
    ~AudioEngine() override;

    AudioEngine(const AudioEngine&) = delete;
    AudioEngine& operator=(const AudioEngine&) = delete;

    bool start() override;
    void stop() override;

    // Safe to call from the UI thread at any time.
    void setGainDb(float db) noexcept override { m_renderer.setGainDb(db); }
    void setToneHz(float hz) noexcept override { m_renderer.setToneHz(hz); }
    void setToneOn(bool on) noexcept override { m_renderer.setToneOn(on); }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData,
                                          int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

private:
    bool openAndStartLocked();
    void closeLocked();

    std::mutex m_mutex;  // guards stream lifecycle; never taken on the audio thread
    std::shared_ptr<oboe::AudioStream> m_stream;
    bool m_wantsToPlay = false;

    bridge::ToneRenderer m_renderer;  // prepared in openAndStartLocked()
};

}  // namespace muffledduck::android
