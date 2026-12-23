#include "muffledduck/audio/MiniaudioOutput.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstddef>
#include <span>
#include <thread>

using namespace muffledduck;
using audio::MiniaudioOutput;

namespace {

class CountingRenderer final : public audio::IAudioRenderer {
public:
    void prepare(double sampleRate, std::size_t maxFrames) override {
        m_sampleRate = sampleRate;
        m_maxFrames = maxFrames;
    }
    void render(std::span<float> stereo) noexcept override {
        std::fill(stereo.begin(), stereo.end(), 0.0f);
        m_frames += static_cast<long long>(stereo.size() / 2);
    }
    [[nodiscard]] double sampleRate() const { return m_sampleRate; }
    [[nodiscard]] std::size_t maxFrames() const { return m_maxFrames; }
    [[nodiscard]] long long frames() const { return m_frames.load(); }

private:
    double m_sampleRate = 0.0;
    std::size_t m_maxFrames = 0;
    std::atomic<long long> m_frames{0};
};

}  // namespace

TEST(MiniaudioOutput, AsksForTheRateItWasGiven) {
    CountingRenderer renderer;
    MiniaudioOutput output(renderer, 44100.0, MiniaudioOutput::Backend::Null);
    EXPECT_FALSE(output.isRunning());
    ASSERT_TRUE(output.start()) << output.lastError();
    EXPECT_TRUE(output.isRunning());
    EXPECT_EQ(renderer.sampleRate(), 44100.0);
    EXPECT_GT(renderer.maxFrames(), 0u);

    // Measured between two moments of a running device, so that what it asks for to start with does not count.
    std::this_thread::sleep_for(std::chrono::milliseconds(200));
    const std::chrono::steady_clock::time_point begin = std::chrono::steady_clock::now();
    const long long before = renderer.frames();
    std::this_thread::sleep_for(std::chrono::seconds(1));
    const long long after = renderer.frames();
    const std::chrono::duration<double> elapsed = std::chrono::steady_clock::now() - begin;
    EXPECT_NEAR(static_cast<double>(after - before) / elapsed.count(), 44100.0, 0.05 * 44100.0);
}

TEST(MiniaudioOutput, DoesNotCallAfterStopAndStartsAgain) {
    CountingRenderer renderer;
    MiniaudioOutput output(renderer, 48000.0, MiniaudioOutput::Backend::Null);
    ASSERT_TRUE(output.start()) << output.lastError();
    EXPECT_TRUE(output.start());  // repeating it is safe
    std::this_thread::sleep_for(std::chrono::milliseconds(100));
    output.stop();
    EXPECT_FALSE(output.isRunning());
    const long long frames = renderer.frames();
    EXPECT_GT(frames, 0);
    std::this_thread::sleep_for(std::chrono::milliseconds(100));
    EXPECT_EQ(renderer.frames(), frames);
    output.stop();

    ASSERT_TRUE(output.start()) << output.lastError();
    std::this_thread::sleep_for(std::chrono::milliseconds(100));
    EXPECT_GT(renderer.frames(), frames);
}

TEST(MiniaudioOutput, TellsWhetherItRunsFromAnotherThread) {
    CountingRenderer renderer;
    MiniaudioOutput output(renderer, 48000.0, MiniaudioOutput::Backend::Null);
    std::atomic<bool> stop{false};
    std::thread reader([&output, &stop] {
        while (!stop.load()) {
            static_cast<void>(output.isRunning());
            std::this_thread::yield();
        }
    });
    for (int i = 0; i < 20; ++i) {
        ASSERT_TRUE(output.start());
        output.stop();
    }
    stop.store(true);
    reader.join();
}
