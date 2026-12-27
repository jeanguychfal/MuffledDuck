#include "muffledduck/beat/Rises.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <numbers>
#include <stdexcept>
#include <utility>
#include <vector>

namespace muffledduck::beat {
namespace {

class Memory final : public core::ISampleSource {
public:
    explicit Memory(std::vector<float> samples) : m_samples(std::move(samples)) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        if (m_failures > 0) {
            --m_failures;
            throw std::runtime_error("unreadable");
        }
        ASSERT_LE(first + out.size(), m_samples.size());
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

    void failOnce() { m_failures = 1; }

private:
    std::vector<float> m_samples;
    int m_failures = 0;
};

[[nodiscard]] std::vector<float> valuesOf(std::vector<float> samples, std::uint32_t rate) {
    Memory sound(std::move(samples));
    Rises rises(sound, rate);
    while (!rises.step()) {
    }
    return rises.values();
}

TEST(RisesTest, AClickIsAtItsTime) {
    for (const std::uint32_t rate : {8000u, 11025u, 16000u, 22050u, 44100u, 48000u, 96000u, 192000u}) {
        // Off the grid of the values, too.
        for (const double at : {0.5, 0.7033, 1.2971}) {
            std::vector<float> samples(rate * 2, 0.0f);
            samples[static_cast<std::size_t>(at * rate)] = 0.8f;

            const std::vector<float> values = valuesOf(std::move(samples), rate);

            ASSERT_EQ(values.size(), 400u) << rate;
            const std::ptrdiff_t largest = std::max_element(values.begin(), values.end()) - values.begin();
            EXPECT_NEAR(static_cast<double>(largest) / kRisesPerSecond, at, 0.005 + 1e-9) << rate << " " << at;
            EXPECT_GT(values[static_cast<std::size_t>(largest)], 4.0f) << rate;
        }
    }
}

// A tone that glides up into band after band is no new sound: each band is compared with its neighbours too.
TEST(RisesTest, AGlidingToneDoesNotRise) {
    constexpr std::uint32_t kRate = 16000;
    std::vector<float> samples(kRate * 6);
    double phase = 0.0;
    for (std::size_t i = 0; i < samples.size(); ++i) {
        const double hz = 500.0 * std::pow(4.0, static_cast<double>(i) / static_cast<double>(samples.size()));
        phase += 2.0 * std::numbers::pi * hz / kRate;
        samples[i] = static_cast<float>(0.5 * std::sin(phase));
    }

    const std::vector<float> values = valuesOf(std::move(samples), kRate);

    // After the start of the tone.
    EXPECT_LT(*std::max_element(values.begin() + 100, values.end() - 10), 1.0f);
}

TEST(RisesTest, SilenceIsZero) {
    const std::vector<float> values = valuesOf(std::vector<float>(16000 * 12, 0.0f), 16000);

    ASSERT_EQ(values.size(), 2400u);
    EXPECT_TRUE(std::all_of(values.begin(), values.end(), [](float value) { return value == 0.0f; }));
}

TEST(RisesTest, TheNumberOfValuesFollowsTheLength) {
    EXPECT_TRUE(valuesOf({}, 48000).empty());
    EXPECT_TRUE(valuesOf(std::vector<float>(239, 0.5f), 48000).empty());
    EXPECT_EQ(valuesOf(std::vector<float>(240, 0.5f), 48000).size(), 1u);
}

// The same click every half second gives the same values, also across the steps of 5 s.
TEST(RisesTest, TheStepsLeaveNoTrace) {
    constexpr std::uint32_t kRate = 16000;
    std::vector<float> samples(kRate * 17, 0.0f);
    for (std::size_t i = 1000; i < samples.size(); i += kRate / 2) {
        samples[i] = 0.5f;
        samples[i + 1] = -0.3f;
    }

    const std::vector<float> values = valuesOf(std::move(samples), kRate);

    ASSERT_EQ(values.size(), 3400u);
    for (std::size_t t = 100; t + 100 < values.size(); ++t) {
        ASSERT_EQ(values[t], values[100 + t % 100]) << t;
    }
}

TEST(RisesTest, TakesFiveSecondsAStep) {
    Memory sound(std::vector<float>(8000 * 12, 0.1f));
    Rises rises(sound, 8000);
    EXPECT_EQ(rises.permille(), 0);

    int previous = 0;
    for (int step = 0; step < 2; ++step) {
        ASSERT_FALSE(rises.step());
        EXPECT_GT(rises.permille(), previous);
        previous = rises.permille();
        EXPECT_TRUE(rises.values().empty());
    }
    ASSERT_TRUE(rises.step());
    EXPECT_EQ(rises.permille(), 1000);
    ASSERT_TRUE(rises.step());
    EXPECT_EQ(rises.permille(), 1000);
    EXPECT_EQ(rises.values().size(), 2400u);
}

TEST(RisesTest, ThrowsWhatTheSoundThrowsAndMayGoOn) {
    std::vector<float> samples(8000 * 7, 0.0f);
    samples[8000 * 6] = 0.5f;
    Memory sound(samples);
    Rises rises(sound, 8000);
    ASSERT_FALSE(rises.step());

    sound.failOnce();
    EXPECT_THROW((void)rises.step(), std::runtime_error);
    while (!rises.step()) {
    }

    EXPECT_EQ(rises.values(), valuesOf(std::move(samples), 8000));
}

TEST(RisesTest, RefusesARateOutOfRange) {
    Memory sound(std::vector<float>(100, 0.0f));
    EXPECT_THROW(Rises(sound, 7999), std::invalid_argument);
    EXPECT_THROW(Rises(sound, 192001), std::invalid_argument);
    EXPECT_NO_THROW(Rises(sound, 8000));
    EXPECT_NO_THROW(Rises(sound, 192000));
}

}  // namespace
}  // namespace muffledduck::beat
