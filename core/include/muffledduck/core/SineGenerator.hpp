#pragma once

#include "muffledduck/core/IAudioProcessor.hpp"

#include <atomic>

namespace muffledduck::core {

/// Test-signal source: overwrites every channel with a sine wave.
/// Frequency and amplitude may be changed from any thread.
class SineGenerator final : public IAudioProcessor {
public:
    explicit SineGenerator(float frequencyHz = 440.0f, float amplitude = 0.25f) noexcept;

    void setFrequency(float hz) noexcept { m_frequencyHz.store(hz, std::memory_order_relaxed); }
    void setAmplitude(float amplitude) noexcept { m_amplitude.store(amplitude, std::memory_order_relaxed); }

    void prepare(const ProcessSpec& spec) override;
    void process(AudioBufferView buffer) noexcept override;
    void reset() noexcept override { m_phase = 0.0; }
    [[nodiscard]] std::string_view name() const noexcept override { return "SineGenerator"; }

private:
    std::atomic<float> m_frequencyHz;
    std::atomic<float> m_amplitude;
    double m_sampleRate = 48000.0;
    double m_phase = 0.0;  ///< In cycles, [0, 1).
};

}  // namespace muffledduck::core
