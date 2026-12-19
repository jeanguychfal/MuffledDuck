#include "muffledduck/core/SineGenerator.hpp"

#include <cmath>
#include <numbers>

namespace muffledduck::core {

SineGenerator::SineGenerator(float frequencyHz, float amplitude) noexcept
    : m_frequencyHz(frequencyHz), m_amplitude(amplitude) {}

void SineGenerator::prepare(const ProcessSpec& spec) {
    m_sampleRate = spec.sampleRate;
    reset();
}

void SineGenerator::process(AudioBufferView buffer) noexcept {
    const double increment = static_cast<double>(m_frequencyHz.load(std::memory_order_relaxed)) / m_sampleRate;
    const float amplitude = m_amplitude.load(std::memory_order_relaxed);
    const std::size_t numFrames = buffer.numFrames();

    double phase = m_phase;
    for (std::size_t frame = 0; frame < numFrames; ++frame) {
        const float sample = amplitude * static_cast<float>(std::sin(2.0 * std::numbers::pi * phase));
        for (std::size_t ch = 0; ch < buffer.numChannels(); ++ch) {
            buffer.channel(ch)[frame] = sample;
        }
        phase += increment;
        phase -= std::floor(phase);
    }
    m_phase = phase;
}

}  // namespace muffledduck::core
