#include "muffledduck/core/SineGenerator.hpp"

#include <cmath>
#include <numbers>

namespace muffledduck::core {

SineGenerator::SineGenerator(float frequencyHz, float amplitude) noexcept
    : frequencyHz_(frequencyHz), amplitude_(amplitude) {}

void SineGenerator::prepare(const ProcessSpec& spec) {
    sampleRate_ = spec.sampleRate;
    reset();
}

void SineGenerator::process(AudioBufferView buffer) noexcept {
    const double increment = static_cast<double>(frequencyHz_.load(std::memory_order_relaxed)) / sampleRate_;
    const float amplitude = amplitude_.load(std::memory_order_relaxed);
    const std::size_t numFrames = buffer.numFrames();

    double phase = phase_;
    for (std::size_t frame = 0; frame < numFrames; ++frame) {
        const auto sample = amplitude * static_cast<float>(std::sin(2.0 * std::numbers::pi * phase));
        for (std::size_t ch = 0; ch < buffer.numChannels(); ++ch) {
            buffer.channel(ch)[frame] = sample;
        }
        phase += increment;
        phase -= std::floor(phase);
    }
    phase_ = phase;
}

}  // namespace muffledduck::core
