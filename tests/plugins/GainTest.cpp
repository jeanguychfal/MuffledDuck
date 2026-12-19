#include "muffledduck/core/AudioBuffer.hpp"
#include "muffledduck/core/Decibels.hpp"
#include "muffledduck/core/SineGenerator.hpp"
#include "muffledduck/plugins/Gain.hpp"
#include "support/SignalMath.hpp"

#include <gtest/gtest.h>

#include <cstddef>
#include <span>

using namespace muffledduck;

namespace {

constexpr double kRate = 48000.0;
constexpr std::size_t kFrames = 4800;

core::AudioBuffer makeTone() {
    core::SineGenerator sine(1000.0f, 0.5f);
    sine.prepare({kRate, kFrames, 2});
    core::AudioBuffer buffer(2, kFrames);
    sine.process(buffer.view());
    return buffer;
}

}  // namespace

TEST(Gain, ZeroDbIsTransparent) {
    core::AudioBuffer reference = makeTone();
    core::AudioBuffer buffer = makeTone();
    plugins::Gain gain(0.0f);
    gain.prepare({kRate, kFrames, 2});
    gain.process(buffer.view());
    for (std::size_t i = 0; i < kFrames; ++i) {
        ASSERT_EQ(buffer.channel(0)[i], reference.channel(0)[i]);
    }
}

TEST(Gain, AppliesRequestedLevelAfterPrepare) {
    core::AudioBuffer buffer = makeTone();
    const double before = test::rms(buffer.channel(0));
    plugins::Gain gain(-6.0f);
    gain.prepare({kRate, kFrames, 2});
    gain.process(buffer.view());
    const double after = test::rms(buffer.channel(1));
    EXPECT_NEAR(core::gainToDb(static_cast<float>(after / before)), -6.0f, 0.01f);
}

TEST(Gain, MinimumIsSilence) {
    core::AudioBuffer buffer = makeTone();
    plugins::Gain gain(plugins::Gain::kMinDb);
    gain.prepare({kRate, kFrames, 2});
    gain.process(buffer.view());
    EXPECT_EQ(test::peak(buffer.channel(0)), 0.0f);
}

TEST(Gain, ClampsOutOfRangeValues) {
    plugins::Gain gain;
    gain.setGainDb(100.0f);
    EXPECT_EQ(gain.gainDb(), plugins::Gain::kMaxDb);
    gain.setGainDb(-1000.0f);
    EXPECT_EQ(gain.gainDb(), plugins::Gain::kMinDb);
}

TEST(Gain, ChangesAreSmoothedWithoutJumps) {
    plugins::Gain gain(0.0f);
    gain.prepare({kRate, kFrames, 1});

    core::AudioBuffer ones(1, kFrames);
    for (float& s : ones.channel(0)) {
        s = 1.0f;
    }
    gain.setGainDb(plugins::Gain::kMinDb);
    gain.process(ones.view());

    // Output on a constant input is the gain curve itself: it must fall gradually
    // (no step bigger than one ramp increment) and end silent after 20 ms.
    std::span<float> curve = ones.channel(0);
    const std::size_t rampFrames = static_cast<std::size_t>(kRate * plugins::Gain::kRampSeconds);
    for (std::size_t i = 1; i < curve.size(); ++i) {
        ASSERT_LE(curve[i - 1] - curve[i], 1.5f / static_cast<float>(rampFrames));
    }
    EXPECT_GT(curve[rampFrames / 2], 0.3f);
    EXPECT_EQ(curve[rampFrames + 1], 0.0f);
}
