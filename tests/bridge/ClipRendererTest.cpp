#include "muffledduck/bridge/ClipRenderer.hpp"

#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstddef>
#include <filesystem>
#include <numbers>
#include <span>
#include <stdexcept>
#include <thread>
#include <vector>

using namespace muffledduck;
using bridge::ClipRenderer;

namespace {

/// Channel `ch` holds the value ch + 1 + frame / 100000, so that a swap, skip or repeat shows.
io::WavData ramps(std::size_t channels, std::size_t frames, double rate = 48000.0) {
    io::WavData clip{core::AudioBuffer(channels, frames), rate};
    for (std::size_t ch = 0; ch < channels; ++ch) {
        for (std::size_t i = 0; i < frames; ++i) {
            clip.buffer.channel(ch)[i] = static_cast<float>(ch + 1) + static_cast<float>(i) / 100000.0f;
        }
    }
    return clip;
}

std::vector<float> render(ClipRenderer& renderer, std::size_t frames) {
    std::vector<float> stereo(frames * 2, -9.0f);
    renderer.render(stereo);
    return stereo;
}

}  // namespace

TEST(ClipRenderer, RefusesWhatItCannotPlay) {
    EXPECT_THROW(ClipRenderer{ramps(3, 100)}, std::invalid_argument);
    EXPECT_THROW(ClipRenderer{ramps(1, 0)}, std::invalid_argument);
    EXPECT_THROW(ClipRenderer{ramps(0, 0)}, std::invalid_argument);
    EXPECT_THROW(ClipRenderer{ramps(1, 100, 4000.0)}, std::invalid_argument);
    EXPECT_THROW(ClipRenderer{ramps(1, 100, 384000.0)}, std::invalid_argument);
    EXPECT_NO_THROW(ClipRenderer{ramps(1, 100, 8000.0)});
    EXPECT_NO_THROW(ClipRenderer{ramps(2, 100, 192000.0)});
}

TEST(ClipRenderer, A24BitFileComesOutAtItsLevelOnBothSides) {
    const std::filesystem::path path = std::filesystem::temp_directory_path() / "md_bridge_clip24.wav";
    std::vector<float> sine(4800);
    for (std::size_t i = 0; i < sine.size(); ++i) {
        const double seconds = static_cast<double>(i) / 48000.0;
        sine[i] = 0.5f * static_cast<float>(std::sin(2.0 * std::numbers::pi * 440.0 * seconds));
    }
    { io::WavAppender(path, 48000).append(sine); }
    ClipRenderer renderer(io::readWav(path));
    renderer.prepare(48000.0, 512);
    renderer.setPlaying(true);
    const std::vector<float> out = render(renderer, sine.size());
    for (std::size_t i = 0; i < sine.size(); ++i) {
        ASSERT_NEAR(out[2 * i], sine[i], 1.0e-6f);
        ASSERT_EQ(out[2 * i], out[2 * i + 1]);
    }
    std::filesystem::remove(path);
}

TEST(ClipRenderer, KeepsStereoSidesApart) {
    ClipRenderer renderer(ramps(2, 100));
    renderer.setPlaying(true);
    const std::vector<float> out = render(renderer, 10);
    EXPECT_FLOAT_EQ(out[18], 1.00009f);
    EXPECT_FLOAT_EQ(out[19], 2.00009f);
}

TEST(ClipRenderer, IsSilentWhenPausedAndGoesOnWhereItWas) {
    ClipRenderer renderer(ramps(1, 1000));
    EXPECT_EQ(render(renderer, 64), std::vector<float>(128, 0.0f));
    EXPECT_EQ(renderer.positionSeconds(), 0.0);
    renderer.setPlaying(true);
    render(renderer, 100);
    renderer.setPlaying(false);
    EXPECT_EQ(render(renderer, 64), std::vector<float>(128, 0.0f));
    EXPECT_DOUBLE_EQ(renderer.positionSeconds(), 100.0 / 48000.0);
    renderer.setPlaying(true);
    EXPECT_FLOAT_EQ(render(renderer, 1)[0], 1.001f);
}

TEST(ClipRenderer, SeeksWithinOneMillisecondAndStaysInTheClip) {
    ClipRenderer renderer(ramps(1, 48000));
    EXPECT_DOUBLE_EQ(renderer.durationSeconds(), 1.0);
    renderer.seek(0.25);
    EXPECT_NEAR(renderer.positionSeconds(), 0.25, 0.001);
    renderer.setPlaying(true);
    EXPECT_FLOAT_EQ(render(renderer, 1)[0], 1.12f);
    renderer.seek(-1.0);
    EXPECT_EQ(renderer.positionSeconds(), 0.0);
    renderer.seek(std::nan(""));
    EXPECT_EQ(renderer.positionSeconds(), 0.0);
    renderer.seek(1.0e30);
    EXPECT_DOUBLE_EQ(renderer.positionSeconds(), 1.0);
    EXPECT_TRUE(renderer.ended());
}

TEST(ClipRenderer, EndsOnce) {
    ClipRenderer renderer(ramps(1, 100));
    renderer.setPlaying(true);
    render(renderer, 64);
    EXPECT_FALSE(renderer.ended());
    const std::vector<float> last = render(renderer, 64);
    EXPECT_FLOAT_EQ(last[70], 1.00099f);
    EXPECT_EQ(last[72], 0.0f);
    EXPECT_TRUE(renderer.ended());
    EXPECT_DOUBLE_EQ(renderer.positionSeconds(), renderer.durationSeconds());
    // Back to the start, it waits for play: it does not start again by itself.
    renderer.seek(0.0);
    EXPECT_FALSE(renderer.ended());
    EXPECT_EQ(render(renderer, 64), std::vector<float>(128, 0.0f));
}

TEST(ClipRenderer, A441KhzClipKeepsItsPitchAndLength) {
    io::WavData clip{core::AudioBuffer(1, 44100), 44100.0};
    for (std::size_t i = 0; i < 44100; ++i) {
        clip.buffer.channel(0)[i] =
            static_cast<float>(std::sin(2.0 * std::numbers::pi * 440.0 * static_cast<double>(i) / 44100.0));
    }
    ClipRenderer renderer(std::move(clip));
    renderer.prepare(44100.0, 512);
    EXPECT_DOUBLE_EQ(renderer.durationSeconds(), 1.0);
    renderer.setPlaying(true);
    const std::vector<float> out = render(renderer, 44100);
    // From the first and last rising zero crossings of the left side, placed between samples.
    double first = -1.0;
    double last = -1.0;
    int periods = -1;
    for (std::size_t i = 1; i < 44100; ++i) {
        const double before = out[2 * (i - 1)];
        const double after = out[2 * i];
        if (before < 0.0 && after >= 0.0) {
            last = static_cast<double>(i - 1) + before / (before - after);
            first = first < 0.0 ? last : first;
            ++periods;
        }
    }
    ASSERT_GT(periods, 0);
    EXPECT_NEAR(1200.0 * std::log2(44100.0 * periods / (last - first) / 440.0), 0.0, 1.0);
    for (std::size_t i = 0; i < 44100; i += 100) {
        ASSERT_NEAR(out[2 * i], std::sin(2.0 * std::numbers::pi * 440.0 * static_cast<double>(i) / 44100.0), 1.0e-6);
    }
}

TEST(ClipRenderer, PlaysAgainWhenAskedTheInstantItEnds) {
    // Seek and play from the control thread while render() is still finishing the block that ended the clip.
    ClipRenderer renderer(ramps(1, 16));
    std::atomic<bool> stop{false};
    std::thread audio([&renderer, &stop] {
        std::vector<float> stereo(64, 0.0f);
        while (!stop.load()) {
            renderer.render(stereo);
            std::this_thread::yield();  // on one core, the other thread must get its turn
        }
    });
    bool lost = false;
    for (int i = 0; i < 200'000 && !lost; ++i) {
        renderer.seek(0.0);
        renderer.setPlaying(true);
        const std::chrono::steady_clock::time_point limit = std::chrono::steady_clock::now() + std::chrono::seconds(2);
        while (!renderer.ended() && !lost) {
            lost = std::chrono::steady_clock::now() > limit;
            std::this_thread::yield();
        }
    }
    stop.store(true);
    audio.join();
    EXPECT_FALSE(lost);
}

TEST(ClipRenderer, IsControlledFromAnotherThreadWhilePlaying) {
    ClipRenderer renderer(ramps(2, 48000));
    std::atomic<bool> stop{false};
    std::thread control([&renderer, &stop] {
        for (int i = 0; !stop.load(); ++i) {
            renderer.setPlaying(i % 3 != 0);
            if (i % 7 == 0) {
                renderer.seek(static_cast<double>(i % 1000) / 1000.0);
            }
            EXPECT_LE(renderer.positionSeconds(), renderer.durationSeconds());
            static_cast<void>(renderer.ended());
        }
    });
    for (int i = 0; i < 2000; ++i) {
        render(renderer, 256);
    }
    stop.store(true);
    control.join();
}
