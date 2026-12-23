#pragma once

#include "muffledduck/audio/IAudioRenderer.hpp"
#include "muffledduck/core/AudioBuffer.hpp"
#include "muffledduck/core/ProcessorChain.hpp"
#include "muffledduck/core/SineGenerator.hpp"
#include "muffledduck/plugins/Gain.hpp"

#include <cstddef>
#include <span>

namespace muffledduck::bridge {

/// The piano's sound, a sine tone and a gain, without a device. Silent until setToneOn(true).
class ToneRenderer final : public audio::IAudioRenderer {
public:
    ToneRenderer();

    // ---- any thread ----
    void setGainDb(float db) noexcept { m_gain->setGainDb(db); }
    void setToneHz(float hz) noexcept { m_tone->setFrequency(hz); }
    /// Note on/off. The SineGenerator ramps its amplitude, so this does not click.
    void setToneOn(bool on) noexcept { m_tone->setAmplitude(on ? kToneAmplitude : 0.0f); }

    void prepare(double sampleRate, std::size_t maxFrames) override;
    void render(std::span<float> stereo) noexcept override;  ///< Silence before prepare().

private:
    static constexpr float kToneAmplitude = 0.25f;

    core::ProcessorChain m_chain;
    core::SineGenerator* m_tone = nullptr;
    plugins::Gain* m_gain = nullptr;
    core::AudioBuffer m_scratch;  ///< Planar work buffer, sized in prepare().
};

}  // namespace muffledduck::bridge
