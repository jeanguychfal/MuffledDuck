#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <span>
#include <vector>

namespace muffledduck::dsp {

/// What a SignalGenerator produces. A plain value: copy it, tweak it, hand it over.
struct SignalSpec {
    static constexpr std::size_t kMaxPartials = 16;

    enum class Shape { Silence, Sine, Harmonics, Noise };

    Shape shape = Shape::Sine;
    double frequencyHz = 440.0;
    /// Detune applied on top of frequencyHz, in cents (100 cents = 1 semitone).
    double detuneCents = 0.0;
    /// Peak amplitude of the tone (Sine, Harmonics) or of the noise (Noise).
    float amplitude = 0.5f;
    /// Relative amplitude of partial k+1 (index 0 = fundamental). Only for Shape::Harmonics.
    std::array<float, kMaxPartials> partials{1.0f};
    /// Inharmonicity B of a stiff string: partial k sits at k * f * sqrt(1 + B k^2). 0 = harmonic.
    double inharmonicity = 0.0;
    /// White noise added to any shape, as a peak amplitude.
    float noiseAmplitude = 0.0f;
    /// Exponential decay time constant in seconds (0 = no decay), like a plucked string.
    double decaySeconds = 0.0;
    std::uint32_t seed = 1;

    [[nodiscard]] double effectiveFrequencyHz() const noexcept;

    // Ready-made specs. Each is a rough imitation, good enough to test pitch detection.
    [[nodiscard]] static SignalSpec silence();
    [[nodiscard]] static SignalSpec sine(double frequencyHz, float amplitude = 0.5f, double detuneCents = 0.0);
    [[nodiscard]] static SignalSpec noise(float amplitude = 0.5f, std::uint32_t seed = 1);
    /// Plucked string: strong low harmonics, decaying.
    [[nodiscard]] static SignalSpec guitarLike(double frequencyHz);
    /// Reed: rich in harmonics, the 2nd and 3rd louder than the fundamental.
    [[nodiscard]] static SignalSpec saxLike(double frequencyHz);
    /// Struck stiff string: slightly sharp upper partials, decaying.
    [[nodiscard]] static SignalSpec pianoLike(double frequencyHz);
};

/// Streams a SignalSpec block by block. render() does not allocate (safe on an audio thread).
class SignalGenerator {
public:
    SignalGenerator() = default;
    SignalGenerator(const SignalSpec& spec, double sampleRate) { prepare(spec, sampleRate); }

    /// Sets the signal and restarts it (phase 0, full amplitude).
    void prepare(const SignalSpec& spec, double sampleRate) noexcept;
    void render(std::span<float> output) noexcept;

    [[nodiscard]] const SignalSpec& spec() const noexcept { return m_spec; }

private:
    [[nodiscard]] float nextNoise() noexcept;

    SignalSpec m_spec;
    double m_sampleRate = 48000.0;
    std::array<double, SignalSpec::kMaxPartials> m_phases{};      ///< In cycles, [0, 1).
    std::array<double, SignalSpec::kMaxPartials> m_increments{};  ///< Cycles per sample.
    double m_envelope = 1.0;
    double m_decayPerSample = 1.0;
    double m_normalization = 1.0;
    std::uint32_t m_noiseState = 1;
};

/// Convenience for tests and offline tools: numSamples of the given signal.
[[nodiscard]] std::vector<float> generateSignal(const SignalSpec& spec, double sampleRate, std::size_t numSamples);

}  // namespace muffledduck::dsp
