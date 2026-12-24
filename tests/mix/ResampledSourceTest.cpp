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

/// A sound in memory that refuses a read outside itself, and remembers the longest one.
class MemorySound final : public core::ISampleSource {
public:
    explicit MemorySound(std::vector<float> samples, std::size_t* longestRead = nullptr)
        : m_samples(std::move(samples)), m_longestRead(longestRead) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        if (first > m_samples.size() || out.size() > m_samples.size() - first) {
            throw std::out_of_range("read outside the sound");
        }
        if (m_longestRead != nullptr) {
            *m_longestRead = std::max(*m_longestRead, out.size());
        }
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

private:
    std::vector<float> m_samples;
    std::size_t* m_longestRead;
};

constexpr double kAmplitude = 0.5;
constexpr std::size_t kEnd = 100;  // the frames near an end of a sound, where the filter sees the silence around it

std::vector<float> sine(double frequency, std::uint32_t rate, std::size_t numFrames) {
    std::vector<float> result(numFrames);
    for (std::size_t i = 0; i < numFrames; ++i) {
        result[i] = static_cast<float>(kAmplitude *
                                       std::sin(2.0 * std::numbers::pi * frequency * static_cast<double>(i) / rate));
    }
    return result;
}

std::unique_ptr<mix::ResampledSource> resampled(std::vector<float> samples, std::uint32_t fromRate,
                                                std::uint32_t toRate) {
    return std::make_unique<mix::ResampledSource>(std::make_unique<MemorySound>(std::move(samples)), fromRate, toRate);
}

std::vector<float> readInBlocks(core::ISampleSource& source, std::size_t blockSize) {
    std::vector<float> result(static_cast<std::size_t>(source.numFrames()));
    const std::span<float> out(result);
    for (std::size_t done = 0; done < result.size(); done += blockSize) {
        source.read(done, out.subspan(done, std::min(blockSize, result.size() - done)));
    }
    return result;
}

/// The sine of `frequency` that fits best the frames [first, first + length): a sin(wt) + b cos(wt).
struct Fit {
    double amplitude = 0.0;
    double phase = 0.0;
    double residue = 0.0;  ///< Of what the sine leaves, RMS.
};

Fit fitSine(std::span<const float> signal, std::size_t first, std::size_t length, double frequency,
            std::uint32_t rate) {
    const double w = 2.0 * std::numbers::pi * frequency / rate;
    double ss = 0.0;
    double cc = 0.0;
    double sc = 0.0;
    double ys = 0.0;
    double yc = 0.0;
    for (std::size_t i = first; i < first + length; ++i) {
        const double s = std::sin(w * static_cast<double>(i));
        const double c = std::cos(w * static_cast<double>(i));
        ss += s * s;
        cc += c * c;
        sc += s * c;
        ys += static_cast<double>(signal[i]) * s;
        yc += static_cast<double>(signal[i]) * c;
    }
    const double determinant = ss * cc - sc * sc;
    const double a = (ys * cc - yc * sc) / determinant;
    const double b = (yc * ss - ys * sc) / determinant;
    double sum = 0.0;
    for (std::size_t i = first; i < first + length; ++i) {
        const double left = static_cast<double>(signal[i]) - a * std::sin(w * static_cast<double>(i)) -
                            b * std::cos(w * static_cast<double>(i));
        sum += left * left;
    }
    return {std::hypot(a, b), std::atan2(b, a), std::sqrt(sum / static_cast<double>(length))};
}

double toDb(double ratio) { return 20.0 * std::log10(ratio); }

/// Residue below the level of the sine, in dB, of one second of a converted tone.
double residueDb(double frequency, std::uint32_t fromRate, std::uint32_t toRate) {
    const std::unique_ptr<mix::ResampledSource> source =
        resampled(sine(frequency, fromRate, fromRate), fromRate, toRate);
    const std::vector<float> out = readInBlocks(*source, 4096);
    const Fit fit = fitSine(out, kEnd, out.size() - 2 * kEnd, frequency, toRate);
    return toDb(fit.residue / (fit.amplitude / std::numbers::sqrt2));
}

TEST(ResampledSource, KeepsA5kHzToneFrom44100To48000) {
    constexpr double kFrequency = 5000.0;
    constexpr std::uint32_t kFrom = 44100;
    constexpr std::uint32_t kTo = 48000;
    const std::unique_ptr<mix::ResampledSource> source = resampled(sine(kFrequency, kFrom, kFrom), kFrom, kTo);
    const std::vector<float> out = readInBlocks(*source, 4096);
    ASSERT_EQ(out.size(), kTo);

    const Fit whole = fitSine(out, kEnd, out.size() - 2 * kEnd, kFrequency, kTo);
    EXPECT_LT(toDb(whole.residue / (whole.amplitude / std::numbers::sqrt2)), -80.0);
    EXPECT_NEAR(toDb(whole.amplitude / kAmplitude), 0.0, 0.01);

    // A wrong frequency turns the phase of the fit from one part of the sound to a later one.
    constexpr std::size_t kLength = 9600;
    constexpr std::size_t kApart = 24000;
    const Fit early = fitSine(out, kEnd, kLength, kFrequency, kTo);
    const Fit late = fitSine(out, kEnd + kApart, kLength, kFrequency, kTo);
    const double turned = std::remainder(late.phase - early.phase, 2.0 * std::numbers::pi);
    const double measured = kFrequency + turned * kTo / (2.0 * std::numbers::pi * kApart);
    EXPECT_NEAR(1200.0 * std::log2(measured / kFrequency), 0.0, 0.1);
}

TEST(ResampledSource, AddsLittleToATone) {
    EXPECT_LT(residueDb(1000.0, 8000, 48000), -75.0);  // 5 kHz is above what 8 kHz can hold
    EXPECT_LT(residueDb(5000.0, 44100, 96000), -75.0);
    EXPECT_LT(residueDb(5000.0, 44101, 48000), -75.0);  // more positions than the table has
}

TEST(ResampledSource, KeepsAConstantAwayFromTheEnds) {
    for (const std::uint32_t fromRate : {8000U, 44100U, 44101U}) {
        const std::unique_ptr<mix::ResampledSource> source = resampled(std::vector<float>(4000, 0.5f), fromRate, 48000);
        const std::vector<float> out = readInBlocks(*source, 1000);
        for (std::size_t i = kEnd; i + kEnd < out.size(); ++i) {
            ASSERT_NEAR(out[i], 0.5f, 1e-4f) << fromRate << " Hz, frame " << i;
        }
    }
}

TEST(ResampledSource, PutsAClickWithinOneFrameOfItsTime) {
    constexpr std::size_t kClick = 12345;
    for (const std::uint32_t fromRate : {8000U, 44100U, 44101U}) {
        std::vector<float> samples(20000, 0.0f);
        samples[kClick] = 1.0f;
        const std::unique_ptr<mix::ResampledSource> source = resampled(samples, fromRate, 48000);
        const std::vector<float> out = readInBlocks(*source, 4096);
        const auto loudest =
            std::max_element(out.begin(), out.end(), [](float a, float b) { return std::fabs(a) < std::fabs(b); });
        EXPECT_NEAR(static_cast<double>(loudest - out.begin()), kClick * 48000.0 / fromRate, 1.0) << fromRate;
    }
}

TEST(ResampledSource, GivesTheSameSamplesInAnyBlocksAndOrder) {
    for (const std::uint32_t fromRate : {44100U, 44101U}) {
        const std::unique_ptr<mix::ResampledSource> source = resampled(sine(997.0, fromRate, 60000), fromRate, 48000);
        const std::vector<float> whole = readInBlocks(*source, 48000);
        EXPECT_EQ(readInBlocks(*source, 1), whole);
        EXPECT_EQ(readInBlocks(*source, 7), whole);

        std::vector<float> middle(100);
        source->read(30000, middle);  // backwards, after the whole sound
        EXPECT_TRUE(std::equal(middle.begin(), middle.end(), whole.begin() + 30000));
    }
}

TEST(ResampledSource, HasSilenceOutsideTheSound) {
    // The first and last frames are computed with zeros around the sound, not with a read past it.
    const std::unique_ptr<mix::ResampledSource> source = resampled(std::vector<float>(3, 0.5f), 8000, 48000);
    const std::vector<float> out = readInBlocks(*source, 5);
    ASSERT_EQ(out.size(), 18U);
    EXPECT_GT(test::peak(out), 0.1f);
    EXPECT_LT(test::peak(out), 0.6f);
}

TEST(ResampledSource, HasTheLengthOfTheSoundAtTheNewRate) {
    EXPECT_EQ(resampled(std::vector<float>(44100), 44100, 48000)->numFrames(), 48000U);
    EXPECT_EQ(resampled(std::vector<float>(100), 44100, 48000)->numFrames(), 109U);  // 108.84
    EXPECT_EQ(resampled(std::vector<float>(10), 44100, 48000)->numFrames(), 11U);    // 10.88
    EXPECT_EQ(resampled(std::vector<float>(3), 32000, 48000)->numFrames(), 5U);      // 4.5
    EXPECT_EQ(resampled({}, 44100, 48000)->numFrames(), 0U);
}

TEST(ResampledSource, ReadsOnlyTheFramesAroundTheBlock) {
    std::size_t longestRead = 0;
    mix::ResampledSource source(std::make_unique<MemorySound>(std::vector<float>(441000), &longestRead), 44100, 48000);
    std::vector<float> out(48000);
    source.read(96000, out);
    EXPECT_GT(longestRead, 0U);
    EXPECT_LE(longestRead, 44100U + 32U);
}

TEST(ResampledSource, LetsTheErrorOfTheSoundPass) {
    class Broken final : public core::ISampleSource {
    public:
        [[nodiscard]] std::uint64_t numFrames() const noexcept override { return 100; }
        void read(std::uint64_t, std::span<float>) override { throw std::runtime_error("broken"); }
    };
    mix::ResampledSource source(std::make_unique<Broken>(), 44100, 48000);
    std::vector<float> out(10);
    EXPECT_THROW(source.read(0, out), std::runtime_error);
}

TEST(ResampledSource, RefusesNoSoundAndRatesItCannotConvert) {
    const auto make = [](std::uint32_t fromRate, std::uint32_t toRate) { resampled({0.0f}, fromRate, toRate); };
    EXPECT_THROW(mix::ResampledSource(nullptr, 44100, 48000), std::invalid_argument);
    EXPECT_THROW(make(0, 48000), std::invalid_argument);
    EXPECT_THROW(make(44100, 0), std::invalid_argument);
    EXPECT_THROW(make(48000, 44100), std::invalid_argument);
    EXPECT_NO_THROW(make(48000, 48000));
}

}  // namespace
