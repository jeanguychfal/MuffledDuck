#include "muffledduck/core/SineGenerator.hpp"

#include <cmath>
#include <numbers>

namespace muffledduck::core {

SineGenerator::SineGenerator(float frequencyHz, float amplitude) noexcept
    : m_frequencyHz(frequencyHz), m_amplitude(amplitude) {
    m_amplitudeSmoother.setCurrentAndTarget(amplitude);
}

void SineGenerator::prepare(const ProcessSpec& spec) {
    m_sampleRate = spec.sampleRate;
    m_amplitudeSmoother.prepare(spec.sampleRate, kAmplitudeRampSeconds);
    reset();
}

void SineGenerator::reset() noexcept {
    m_phase = 0.0;
    m_amplitudeSmoother.setCurrentAndTarget(m_amplitude.load(std::memory_order_relaxed));
}

void SineGenerator::process(AudioBufferView buffer) noexcept {
    const double increment = static_cast<double>(m_frequencyHz.load(std::memory_order_relaxed)) / m_sampleRate;
    m_amplitudeSmoother.setTarget(m_amplitude.load(std::memory_order_relaxed));
    const std::size_t numFrames = buffer.numFrames();

    double phase = m_phase;
    for (std::size_t frame = 0; frame < numFrames; ++frame) {
        const float sample = m_amplitudeSmoother.next() * static_cast<float>(std::sin(2.0 * std::numbers::pi * phase));
        for (std::size_t ch = 0; ch < buffer.numChannels(); ++ch) {
            buffer.channel(ch)[frame] = sample;
        }
        phase += increment;
        phase -= std::floor(phase);
    }
    m_phase = phase;
}

}  // namespace muffledduck::core
