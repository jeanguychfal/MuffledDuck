#pragma once

#include "muffledduck/core/AudioBuffer.hpp"
#include "muffledduck/core/ProcessorChain.hpp"
#include "muffledduck/core/SineGenerator.hpp"
#include "muffledduck/plugins/Gain.hpp"

#include <oboe/Oboe.h>

#include <memory>
#include <mutex>

namespace muffledduck::android {

/// Real-time host for the plugin chain on Android.
///
/// Its only job is to connect an Oboe output stream to a core::ProcessorChain:
/// the DSP itself lives in the portable libraries and is tested on desktop.
class AudioEngine final : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    AudioEngine();
    ~AudioEngine() override;

    AudioEngine(const AudioEngine&) = delete;
    AudioEngine& operator=(const AudioEngine&) = delete;

    bool start();
    void stop();

    // Safe to call from the UI thread at any time.
    void setGainDb(float db) noexcept { m_gain->setGainDb(db); }
    void setToneHz(float hz) noexcept { m_tone->setFrequency(hz); }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData,
                                          int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

private:
    bool openAndStartLocked();
    void closeLocked();

    std::mutex m_mutex;  // guards stream lifecycle; never taken on the audio thread
    std::shared_ptr<oboe::AudioStream> m_stream;
    bool m_wantsToPlay = false;

    core::ProcessorChain m_chain;
    core::SineGenerator* m_tone = nullptr;
    plugins::Gain* m_gain = nullptr;
    core::AudioBuffer m_scratch;  // planar work buffer, sized in openAndStartLocked()
};

}  // namespace muffledduck::android
