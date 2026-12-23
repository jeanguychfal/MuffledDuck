#include "muffledduck/bridge/ToneRenderer.hpp"

#include "support/SignalMath.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstddef>
#include <memory>
#include <numbers>
#include <span>
#include <thread>
#include <vector>

using namespace muffledduck;
using bridge::ToneRenderer;

namespace {

constexpr double kRate = 48000.0;

/// Renders `frames` stereo frames in calls of `block` frames, checks that both sides are equal, returns one.
std::vector<float> renderLeft(ToneRenderer& renderer, std::size_t frames, std::size_t block) {
    std::vector<float> stereo(frames * 2);
    for (std::size_t done = 0; done < frames; done += block) {
        renderer.render(std::span<float>(stereo).subspan(done * 2, std::min(block, frames - done) * 2));
    }
    std::vector<float> left(frames);
    for (std::size_t i = 0; i < frames; ++i) {
        left[i] = stereo[2 * i];
        EXPECT_EQ(stereo[2 * i], stereo[2 * i + 1]);
    }
    return left;
}

/// From the first and last rising zero crossings, placed between samples.
double frequencyOf(std::span<const float> samples) {
    double first = -1.0;
    double last = -1.0;
    int periods = 0;
    for (std::size_t i = 1; i < samples.size(); ++i) {
        if (samples[i - 1] < 0.0f && samples[i] >= 0.0f) {
            const double at = static_cast<double>(i - 1) +
                              static_cast<double>(samples[i - 1]) / static_cast<double>(samples[i - 1] - samples[i]);
            if (first < 0.0) {
                first = at;
            } else {
                ++periods;
            }
            last = at;
        }
    }
    return periods == 0 ? 0.0 : kRate * periods / (last - first);
}

}  // namespace

TEST(ToneRenderer, IsSilentBeforePrepareAndUntilANoteStarts) {
    ToneRenderer renderer;
    std::vector<float> stereo(128, 1.0f);
    renderer.setToneOn(true);
    renderer.render(stereo);
    EXPECT_EQ(stereo, std::vector<float>(128, 0.0f));

    renderer.setToneOn(false);
    renderer.prepare(kRate, 256);
    EXPECT_EQ(test::peak(renderLeft(renderer, 4800, 256)), 0.0f);
}

TEST(ToneRenderer, PlaysA440WithinOneCent) {
    ToneRenderer renderer;
    renderer.prepare(kRate, 256);
    renderer.setToneHz(440.0f);
    renderer.setToneOn(true);
    const std::vector<float> sound = renderLeft(renderer, 48000, 256);
    const double cents = 1200.0 * std::log2(frequencyOf(std::span<const float>(sound).subspan(4800)) / 440.0);
    EXPECT_NEAR(cents, 0.0, 1.0);
}

TEST(ToneRenderer, HasTheLevelOfAQuarterSineAtMinus12Db) {
    ToneRenderer renderer;
    renderer.prepare(kRate, 256);
    renderer.setToneOn(true);
    const std::vector<float> sound = renderLeft(renderer, 48000 + 4800, 256);
    // The level of the phone's chain before it moved here: a sine of 0.25, then a gain of -12 dB.
    const double expected = 0.25 * std::pow(10.0, -12.0 / 20.0) / std::numbers::sqrt2;
    const double level = test::rms(std::span<const float>(sound).subspan(4800));
    EXPECT_NEAR(20.0 * std::log10(level / expected), 0.0, 0.1);
}

TEST(ToneRenderer, SoundsTheSameForAnyBlockSize) {
    ToneRenderer small;
    ToneRenderer large;
    small.prepare(kRate, 64);
    large.prepare(kRate, 1000);
    small.setToneOn(true);
    large.setToneOn(true);
    EXPECT_EQ(renderLeft(small, 8000, 64), renderLeft(large, 8000, 1000));

    ToneRenderer split;  // asked for more than its block at once
    split.prepare(kRate, 64);
    split.setToneOn(true);
    ToneRenderer whole;
    whole.prepare(kRate, 8000);
    whole.setToneOn(true);
    EXPECT_EQ(renderLeft(split, 8000, 8000), renderLeft(whole, 8000, 8000));
}

TEST(ToneRenderer, ANoteStartsAndStopsWithoutAJump) {
    ToneRenderer renderer;
    renderer.prepare(kRate, 256);
    renderer.setGainDb(0.0f);
    renderer.prepare(kRate, 256);  // without the ramp of the gain
    std::vector<float> sound = renderLeft(renderer, 1000, 256);
    renderer.setToneOn(true);
    std::vector<float> part = renderLeft(renderer, 4811, 256);
    sound.insert(sound.end(), part.begin(), part.end());
    renderer.setToneOn(false);
    part = renderLeft(renderer, 4800, 256);
    sound.insert(sound.end(), part.begin(), part.end());

    // The steepest step of the sine, plus one step of the 10 ms ramp.
    const float limit = static_cast<float>(0.25 * 2.0 * std::numbers::pi * 440.0 / kRate + 0.25 / 480.0);
    for (std::size_t i = 1; i < sound.size(); ++i) {
        ASSERT_LE(std::fabs(sound[i] - sound[i - 1]), limit) << "at " << i;
    }
    EXPECT_NEAR(test::peak(sound), 0.25f, 0.001f);
    EXPECT_EQ(sound.back(), 0.0f);
}

TEST(ToneRenderer, TakesSettingsFromAnotherThreadWhilePlaying) {
    ToneRenderer renderer;
    renderer.prepare(kRate, 256);
    std::atomic<bool> stop{false};
    std::thread control([&renderer, &stop] {
        for (int i = 0; !stop.load(); ++i) {
            renderer.setToneOn(i % 2 == 0);
            renderer.setToneHz(220.0f + static_cast<float>(i % 100));
            renderer.setGainDb(static_cast<float>(-(i % 30)));
        }
    });
    const std::vector<float> sound = renderLeft(renderer, 48000, 256);
    stop.store(true);
    control.join();
    EXPECT_LE(test::peak(sound), 0.251f);
}
