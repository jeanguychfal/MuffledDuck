#include "muffledduck/dsp/SignalGenerator.hpp"

#include <cmath>
#include <numbers>

namespace muffledduck::dsp {

double SignalSpec::effectiveFrequencyHz() const noexcept {
    return frequencyHz * std::pow(2.0, detuneCents / 1200.0);
}

SignalSpec SignalSpec::silence() {
    SignalSpec spec;
    spec.shape = Shape::Silence;
    return spec;
}

SignalSpec SignalSpec::sine(double frequencyHz, float amplitude, double detuneCents) {
    SignalSpec spec;
    spec.shape = Shape::Sine;
    spec.frequencyHz = frequencyHz;
    spec.amplitude = amplitude;
    spec.detuneCents = detuneCents;
    return spec;
}

SignalSpec SignalSpec::noise(float amplitude, std::uint32_t seed) {
    SignalSpec spec;
    spec.shape = Shape::Noise;
    spec.amplitude = amplitude;
    spec.seed = seed;
    return spec;
}

SignalSpec SignalSpec::guitarLike(double frequencyHz) {
    SignalSpec spec;
    spec.shape = Shape::Harmonics;
    spec.frequencyHz = frequencyHz;
    spec.partials = {1.0f, 0.8f, 0.6f, 0.45f, 0.3f, 0.2f, 0.15f, 0.1f, 0.07f, 0.05f};
    spec.decaySeconds = 1.5;
    spec.noiseAmplitude = 0.005f;
    return spec;
}

SignalSpec SignalSpec::saxLike(double frequencyHz) {
    SignalSpec spec;
    spec.shape = Shape::Harmonics;
    spec.frequencyHz = frequencyHz;
    spec.partials = {0.6f, 1.0f, 0.9f, 0.7f, 0.6f, 0.45f, 0.35f, 0.25f, 0.2f, 0.15f, 0.1f, 0.08f};
    spec.noiseAmplitude = 0.01f;
    return spec;
}

SignalSpec SignalSpec::pianoLike(double frequencyHz) {
    SignalSpec spec;
    spec.shape = Shape::Harmonics;
    spec.frequencyHz = frequencyHz;
    spec.partials = {1.0f, 0.5f, 0.35f, 0.25f, 0.18f, 0.12f, 0.08f, 0.05f};
    spec.inharmonicity = 0.0004;
    spec.decaySeconds = 2.0;
    spec.noiseAmplitude = 0.002f;
    return spec;
}

void SignalGenerator::prepare(const SignalSpec& spec, double sampleRate) noexcept {
    m_spec = spec;
    m_sampleRate = sampleRate > 0.0 ? sampleRate : 48000.0;
    m_phases.fill(0.0);
    m_increments.fill(0.0);
    m_envelope = 1.0;
    m_decayPerSample = spec.decaySeconds > 0.0 ? std::exp(-1.0 / (spec.decaySeconds * m_sampleRate)) : 1.0;
    m_noiseState = spec.seed != 0 ? spec.seed : 1;

    const double nyquist = m_sampleRate / 2.0;
    const double f0 = spec.effectiveFrequencyHz();
    double sum = 0.0;
    if (spec.shape == SignalSpec::Shape::Sine) {
        m_increments[0] = f0 / m_sampleRate;
        sum = 1.0;
    } else if (spec.shape == SignalSpec::Shape::Harmonics) {
        for (std::size_t k = 0; k < SignalSpec::kMaxPartials; ++k) {
            const double number = static_cast<double>(k + 1);
            const double frequency = number * f0 * std::sqrt(1.0 + spec.inharmonicity * number * number);
            if (frequency < nyquist && spec.partials[k] != 0.0f) {
                m_increments[k] = frequency / m_sampleRate;
                sum += std::fabs(static_cast<double>(spec.partials[k]));
            }
        }
    }
    // Scale so that the partials can never add up to more than `amplitude`.
    m_normalization = sum > 0.0 ? 1.0 / sum : 1.0;
}

float SignalGenerator::nextNoise() noexcept {
    // xorshift32: deterministic, no allocation, good enough for test noise.
    m_noiseState ^= m_noiseState << 13U;
    m_noiseState ^= m_noiseState >> 17U;
    m_noiseState ^= m_noiseState << 5U;
    return static_cast<float>(static_cast<double>(m_noiseState) / 4294967295.0 * 2.0 - 1.0);
}

void SignalGenerator::render(std::span<float> output) noexcept {
    const SignalSpec::Shape shape = m_spec.shape;
    const double amplitude = static_cast<double>(m_spec.amplitude);
    for (float& sample : output) {
        double value = 0.0;
        if (shape == SignalSpec::Shape::Sine || shape == SignalSpec::Shape::Harmonics) {
            for (std::size_t k = 0; k < SignalSpec::kMaxPartials; ++k) {
                if (m_increments[k] == 0.0) {
                    continue;
                }
                const double gain = shape == SignalSpec::Shape::Sine ? 1.0 : static_cast<double>(m_spec.partials[k]);
                value += gain * std::sin(2.0 * std::numbers::pi * m_phases[k]);
                m_phases[k] += m_increments[k];
                m_phases[k] -= std::floor(m_phases[k]);
            }
            value *= amplitude * m_normalization * m_envelope;
            m_envelope *= m_decayPerSample;
        } else if (shape == SignalSpec::Shape::Noise) {
            value = amplitude * static_cast<double>(nextNoise());
        }
        if (m_spec.noiseAmplitude != 0.0f) {
            value += static_cast<double>(m_spec.noiseAmplitude) * static_cast<double>(nextNoise());
        }
        sample = static_cast<float>(value);
    }
}

std::vector<float> generateSignal(const SignalSpec& spec, double sampleRate, std::size_t numSamples) {
    std::vector<float> samples(numSamples);
    SignalGenerator generator(spec, sampleRate);
    generator.render(samples);
    return samples;
}

}  // namespace muffledduck::dsp
