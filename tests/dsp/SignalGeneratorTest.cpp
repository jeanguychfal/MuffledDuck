#include "muffledduck/dsp/SignalGenerator.hpp"

#include "support/SignalMath.hpp"

#include <gtest/gtest.h>

#include <cmath>
#include <vector>

namespace muffledduck::dsp {
namespace {

constexpr double kSampleRate = 48000.0;

/// Frequency from rising zero crossings (good for a pure sine).
double zeroCrossingFrequency(const std::vector<float>& samples) {
    std::size_t first = 0;
    std::size_t last = 0;
    std::size_t crossings = 0;
    for (std::size_t i = 1; i < samples.size(); ++i) {
        if (samples[i - 1] < 0.0f && samples[i] >= 0.0f) {
            if (crossings == 0) {
                first = i;
            }
            last = i;
            ++crossings;
        }
    }
    return static_cast<double>(crossings - 1) * kSampleRate / static_cast<double>(last - first);
}

TEST(SignalGenerator, ProducesTheRequestedLength) {
    EXPECT_EQ(generateSignal(SignalSpec::sine(440.0), kSampleRate, 1234).size(), 1234u);
}

TEST(SignalGenerator, SineHasTheRequestedAmplitudeAndFrequency) {
    const std::vector<float> samples = generateSignal(SignalSpec::sine(440.0, 0.5f), kSampleRate, 48000);
    EXPECT_NEAR(test::peak(samples), 0.5f, 1e-3);
    EXPECT_NEAR(test::rms(samples), 0.5 / std::sqrt(2.0), 1e-3);
    EXPECT_NEAR(zeroCrossingFrequency(samples), 440.0, 0.1);
}

TEST(SignalGenerator, DetuneShiftsTheFrequencyByCents) {
    const SignalSpec spec = SignalSpec::sine(440.0, 0.5f, 100.0);
    EXPECT_NEAR(spec.effectiveFrequencyHz(), 466.16, 0.01);
    EXPECT_NEAR(zeroCrossingFrequency(generateSignal(spec, kSampleRate, 48000)), 466.16, 0.1);
}

TEST(SignalGenerator, SilenceIsAllZeros) {
    for (const float s : generateSignal(SignalSpec::silence(), kSampleRate, 1000)) {
        EXPECT_EQ(s, 0.0f);
    }
}

TEST(SignalGenerator, NoiseIsBoundedAndRepeatable) {
    const std::vector<float> a = generateSignal(SignalSpec::noise(0.3f, 42), kSampleRate, 10000);
    const std::vector<float> b = generateSignal(SignalSpec::noise(0.3f, 42), kSampleRate, 10000);
    const std::vector<float> c = generateSignal(SignalSpec::noise(0.3f, 43), kSampleRate, 10000);
    EXPECT_EQ(a, b);
    EXPECT_NE(a, c);
    EXPECT_LE(test::peak(a), 0.3f);
    // Uniform noise in [-A, A] has RMS A / sqrt(3).
    EXPECT_NEAR(test::rms(a), 0.3 / std::sqrt(3.0), 0.01);
}

TEST(SignalGenerator, HarmonicsNeverExceedTheAmplitude) {
    for (const SignalSpec& spec : {SignalSpec::guitarLike(82.41), SignalSpec::saxLike(233.08), SignalSpec::pianoLike(27.5)}) {
        SignalSpec quiet = spec;
        quiet.noiseAmplitude = 0.0f;
        quiet.amplitude = 0.8f;
        EXPECT_LE(test::peak(generateSignal(quiet, kSampleRate, 48000)), 0.8f + 1e-4);
    }
}

TEST(SignalGenerator, DecayReducesTheLevel) {
    SignalSpec spec = SignalSpec::guitarLike(110.0);
    spec.noiseAmplitude = 0.0f;
    const std::vector<float> samples = generateSignal(spec, kSampleRate, 96000);
    const std::span<const float> all(samples);
    EXPECT_GT(test::rms(all.first(4800)), 2.0 * test::rms(all.last(4800)));
}

TEST(SignalGenerator, BlockByBlockEqualsAllAtOnce) {
    const SignalSpec spec = SignalSpec::saxLike(233.08);
    const std::vector<float> whole = generateSignal(spec, kSampleRate, 1000);
    SignalGenerator generator(spec, kSampleRate);
    std::vector<float> blocks(1000);
    for (std::size_t start = 0; start < 1000; start += 128) {
        generator.render(std::span<float>(blocks).subspan(start, std::min<std::size_t>(128, 1000 - start)));
    }
    EXPECT_EQ(blocks, whole);
}

}  // namespace
}  // namespace muffledduck::dsp
