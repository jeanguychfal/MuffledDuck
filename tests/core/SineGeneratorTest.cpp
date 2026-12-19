#include "muffledduck/core/AudioBuffer.hpp"
#include "muffledduck/core/SineGenerator.hpp"
#include "support/SignalMath.hpp"

#include <gtest/gtest.h>

#include <cmath>
#include <span>

using namespace muffledduck;

TEST(SineGenerator, HasExpectedLevel) {
    core::SineGenerator sine(1000.0f, 0.5f);
    sine.prepare({48000.0, 48000, 2});
    core::AudioBuffer buffer(2, 48000);
    sine.process(buffer.view());

    // A sine of amplitude A has RMS A/sqrt(2).
    EXPECT_NEAR(test::rms(buffer.channel(0)), 0.5 / std::sqrt(2.0), 1e-3);
    EXPECT_NEAR(test::peak(buffer.channel(1)), 0.5f, 1e-3f);
}

TEST(SineGenerator, HasExpectedFrequency) {
    constexpr double kRate = 48000.0;
    core::SineGenerator sine(100.0f, 1.0f);
    sine.prepare({kRate, 48000, 1});
    core::AudioBuffer buffer(1, 48000);  // one second
    sine.process(buffer.view());

    int upwardCrossings = 0;
    std::span<float> samples = buffer.channel(0);
    for (std::size_t i = 1; i < samples.size(); ++i) {
        if (samples[i - 1] < 0.0f && samples[i] >= 0.0f) {
            ++upwardCrossings;
        }
    }
    EXPECT_NEAR(upwardCrossings, 100, 1);
}

TEST(SineGenerator, IsContinuousAcrossBlocks) {
    core::SineGenerator split(440.0f, 1.0f);
    core::SineGenerator whole(440.0f, 1.0f);
    split.prepare({48000.0, 256, 1});
    whole.prepare({48000.0, 256, 1});

    core::AudioBuffer a(1, 256);
    core::AudioBuffer b(1, 256);
    split.process(a.view(100));
    split.process(a.view(100));  // second block continues the phase
    whole.process(b.view(200));
    EXPECT_NEAR(a.channel(0)[99], b.channel(0)[199], 1e-5f);
}

TEST(SineGenerator, AmplitudeChangeIsRampedWithoutJumps) {
    constexpr double kRate = 48000.0;
    constexpr std::size_t kRampFrames = 480;  // kAmplitudeRampSeconds at 48 kHz
    core::SineGenerator sine(100.0f, 1.0f);
    sine.prepare({kRate, 4800, 1});
    core::AudioBuffer buffer(1, 4800);

    sine.setAmplitude(0.0f);  // note off
    sine.process(buffer.view());
    std::span<float> samples = buffer.channel(0);

    // At 100 Hz one sample moves the sine by at most 2*pi*100/48000 ~ 0.013: a bigger step is a click.
    for (std::size_t i = 1; i < samples.size(); ++i) {
        EXPECT_LT(std::fabs(samples[i] - samples[i - 1]), 0.02f) << "at frame " << i;
    }
    EXPECT_GT(test::peak(samples.first(kRampFrames / 2)), 0.0f);
    EXPECT_EQ(test::peak(samples.subspan(kRampFrames)), 0.0f);
}

TEST(SineGenerator, SilentAfterResetWithZeroAmplitude) {
    core::SineGenerator sine(440.0f, 0.0f);
    sine.prepare({48000.0, 256, 1});
    core::AudioBuffer buffer(1, 256);
    sine.process(buffer.view());
    EXPECT_EQ(test::peak(buffer.channel(0)), 0.0f);
}
