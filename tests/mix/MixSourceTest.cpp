#include "muffledduck/mix/MixSource.hpp"
#include "muffledduck/mix/ResampledSource.hpp"
#include "support/SignalMath.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <numbers>
#include <span>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

using namespace muffledduck;

namespace {

/// A sound that is computed, not stored, so it can be long. It refuses a read outside itself and can fail.
class TestSound final : public core::ISampleSource {
public:
    TestSound(std::uint64_t numFrames, float value) : m_numFrames(numFrames), m_value(value) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_numFrames; }

    void read(std::uint64_t first, std::span<float> out) override {
        if (first > m_numFrames || out.size() > m_numFrames - first) {
            throw std::out_of_range("read outside the sound");
        }
        if (m_broken) {
            throw std::runtime_error("cannot read the samples");
        }
        if (m_longestRead != nullptr) {
            *m_longestRead = std::max(*m_longestRead, out.size());
        }
        for (std::size_t i = 0; i < out.size(); ++i) {
            // A value that says which frame of the sound it is.
            out[i] = m_value + static_cast<float>((first + i) % 1000) / 10000.0f;
        }
    }

    bool m_broken = false;
    std::size_t* m_longestRead = nullptr;

private:
    std::uint64_t m_numFrames;
    float m_value;
};

float sampleOf(float value, std::uint64_t frame) { return value + static_cast<float>(frame % 1000) / 10000.0f; }

mix::MixSource::Sound sound(std::uint64_t numFrames, float value, std::uint64_t start = 0, float gain = 1.0f) {
    return {std::make_unique<TestSound>(numFrames, value), start, gain};
}

template <typename... Sounds>
mix::MixSource mixOf(Sounds... sounds) {
    std::vector<mix::MixSource::Sound> list;
    (list.push_back(std::move(sounds)), ...);
    return mix::MixSource(std::move(list));
}

std::vector<float> readInBlocks(core::ISampleSource& source, std::size_t blockSize) {
    std::vector<float> result(static_cast<std::size_t>(source.numFrames()), 42.0f);
    const std::span<float> out(result);
    for (std::size_t done = 0; done < result.size(); done += blockSize) {
        source.read(done, out.subspan(done, std::min(blockSize, result.size() - done)));
    }
    return result;
}

TEST(MixSource, GivesOneSoundAtZeroAndGainOneUnchanged) {
    mix::MixSource source = mixOf(sound(5000, -0.7f));
    const std::vector<float> out = readInBlocks(source, 512);
    ASSERT_EQ(out.size(), 5000U);
    for (std::size_t i = 0; i < out.size(); ++i) {
        ASSERT_EQ(out[i], sampleOf(-0.7f, i)) << i;
    }
}

TEST(MixSource, StartsEachSoundAtItsFrameAndLeavesGapsSilent) {
    mix::MixSource source = mixOf(sound(100, 0.25f, 10), sound(50, 0.5f, 300), sound(40, 0.125f, 90));
    ASSERT_EQ(source.numFrames(), 350U);  // the end of the one that ends last, not of the last of the list

    const std::vector<float> out = readInBlocks(source, 350);
    for (std::uint64_t i = 0; i < out.size(); ++i) {
        float expected = 0.0f;
        if (i >= 10 && i < 110) {
            expected += sampleOf(0.25f, i - 10);
        }
        if (i >= 90 && i < 130) {
            expected += sampleOf(0.125f, i - 90);
        }
        if (i >= 300) {
            expected += sampleOf(0.5f, i - 300);
        }
        ASSERT_EQ(out[i], expected) << i;
    }
}

TEST(MixSource, AppliesEachGainAndDoesNotLimitTheSum) {
    const float down = std::pow(10.0f, -6.0f / 20.0f);
    const float up = std::pow(10.0f, 12.0f / 20.0f);
    mix::MixSource source = mixOf(sound(1, 0.5f, 0, down), sound(1, 0.5f, 1, up), sound(1, 0.9f, 2), sound(1, 0.9f, 2));
    const std::vector<float> out = readInBlocks(source, 3);
    EXPECT_NEAR(20.0 * std::log10(out[0] / 0.5), -6.0, 0.01);
    EXPECT_NEAR(20.0 * std::log10(out[1] / 0.5), 12.0, 0.01);
    EXPECT_FLOAT_EQ(out[2], 1.8f);
}

TEST(MixSource, GivesTheSameSamplesInAnyBlocksAndOrder) {
    mix::MixSource source = mixOf(sound(60000, 0.25f, 123, 0.5f), sound(20000, -0.5f, 70000),
                                  mix::MixSource::Sound{std::make_unique<mix::ResampledSource>(
                                                            std::make_unique<TestSound>(40000, 0.1f), 44100, 48000),
                                                        5000, 1.5f});
    const std::vector<float> whole = readInBlocks(source, 48000);
    ASSERT_EQ(whole.size(), 90000U);
    EXPECT_EQ(readInBlocks(source, 1), whole);
    EXPECT_EQ(readInBlocks(source, 7), whole);

    std::vector<float> middle(100);
    source.read(65000, middle);
    EXPECT_TRUE(std::equal(middle.begin(), middle.end(), whole.begin() + 65000));
}

TEST(MixSource, HasNothingWithoutASound) {
    mix::MixSource source(std::vector<mix::MixSource::Sound>{});
    EXPECT_EQ(source.numFrames(), 0U);
    std::vector<float> out(4, 1.0f);
    source.read(0, out);
    EXPECT_EQ(test::peak(out), 0.0f);
}

TEST(MixSource, ReadsNoMoreThanTheBlockOfALongSound) {
    constexpr std::uint64_t kHalfAnHour = 30ULL * 60 * 48000;
    std::size_t longestRead = 0;
    auto longSound = std::make_unique<TestSound>(kHalfAnHour, 0.25f);
    longSound->m_longestRead = &longestRead;
    mix::MixSource source = mixOf(mix::MixSource::Sound{std::move(longSound), 48000, 1.0f});

    std::vector<float> out(48000);
    source.read(kHalfAnHour, out);
    EXPECT_EQ(longestRead, 48000U);
    EXPECT_EQ(out.back(), sampleOf(0.25f, kHalfAnHour - 1));
}

TEST(MixSource, SaysWhichSoundCannotBeRead) {
    auto broken = std::make_unique<TestSound>(100, 0.0f);
    broken->m_broken = true;
    mix::MixSource source = mixOf(sound(100, 0.0f), mix::MixSource::Sound{std::move(broken), 200, 1.0f});

    std::vector<float> out(100);
    source.read(0, out);  // the broken one is not heard there: it is not read
    try {
        source.read(150, out);
        FAIL() << "no error";
    } catch (const mix::SoundReadError& error) {
        EXPECT_EQ(error.index(), 1U);
        EXPECT_EQ(std::string(error.what()), "cannot read the samples");
    }
}

}  // namespace
