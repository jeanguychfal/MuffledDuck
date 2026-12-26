#include "muffledduck/edit/LoudnessMeter.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <complex>
#include <cstddef>
#include <cstdint>
#include <numbers>
#include <span>
#include <stdexcept>
#include <utility>
#include <vector>

namespace muffledduck::edit {
namespace {

class MemorySource final : public core::ISampleSource {
public:
    explicit MemorySource(std::vector<float> samples) : m_samples(std::move(samples)) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        if (first > m_samples.size() || out.size() > m_samples.size() - first) {
            throw std::out_of_range("read past the end");
        }
        m_largestRead = std::max(m_largestRead, out.size());
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

    [[nodiscard]] std::size_t largestRead() const noexcept { return m_largestRead; }

private:
    std::vector<float> m_samples;
    std::size_t m_largestRead = 0;
};

class FailingSource final : public core::ISampleSource {
public:
    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return 1000; }

    void read(std::uint64_t, std::span<float>) override { throw std::runtime_error("not read"); }
};

/// A full tone, at its peak at the first frame.
std::vector<float> tone(std::size_t numFrames, double hz, std::uint32_t rate) {
    std::vector<float> samples(numFrames);
    for (std::size_t n = 0; n < numFrames; ++n) {
        samples[n] = static_cast<float>(std::cos(2.0 * std::numbers::pi * hz * static_cast<double>(n) / rate));
    }
    return samples;
}

std::vector<float> loudnessOfSamples(std::vector<float> samples, std::uint32_t rate) {
    MemorySource source(std::move(samples));
    return loudnessOf(source, rate);
}

/// The mean of p[from] on: after the filters have settled.
double meanFrom(const std::vector<float>& p, std::size_t from) {
    double sum = 0.0;
    for (std::size_t k = from; k < p.size(); ++k) {
        sum += static_cast<double>(p[k]);
    }
    return sum / static_cast<double>(p.size() - from);
}

double decibels(double p) { return -0.691 + 10.0 * std::log10(p); }

/// The level of a full tone of `hz` through the two filters of ADR 0017, worked out from their transfer functions.
double formulaDb(double hz, std::uint32_t rate) {
    const std::complex<double> z = std::polar(1.0, -2.0 * std::numbers::pi * hz / rate);  // z^-1
    const auto response = [&z](double b0, double b1, double b2, double a1, double a2) {
        return (b0 + b1 * z + b2 * z * z) / (1.0 + a1 * z + a2 * z * z);
    };
    double k = std::tan(std::numbers::pi * 1681.974 / rate);
    double q = 0.7071752;
    const double v = std::pow(10.0, 3.999844 / 20.0);
    const double b = std::pow(v, 0.4996668);
    double a0 = 1.0 + k / q + k * k;
    const std::complex<double> shelf = response((v + b * k / q + k * k) / a0, 2.0 * (k * k - v) / a0,
                                                (v - b * k / q + k * k) / a0, 2.0 * (k * k - 1.0) / a0,
                                                (1.0 - k / q + k * k) / a0);
    k = std::tan(std::numbers::pi * 38.13547 / rate);
    q = 0.5003270;
    a0 = 1.0 + k / q + k * k;
    const std::complex<double> highPass =
        response(1.0, -2.0, 1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0);
    return decibels(0.5 * std::norm(shelf * highPass));
}

TEST(LoudnessMeterTest, AFullToneAt997HzIsAt3DbUnderFullScale) {
    for (const std::uint32_t rate : {8000u, 44100u, 48000u, 96000u, 192000u}) {
        SCOPED_TRACE(rate);
        const std::vector<float> p = loudnessOfSamples(tone(2 * rate, 997.0, rate), rate);
        EXPECT_NEAR(decibels(meanFrom(p, 50)), -3.01, rate == 8000 ? 0.2 : 0.05);
    }
}

TEST(LoudnessMeterTest, WeighsLowAndHighTonesAsTheFormula) {
    for (const std::uint32_t rate : {8000u, 44100u, 48000u, 96000u, 192000u}) {
        for (const double hz : {100.0, 1000.0, 10000.0}) {
            if (hz >= rate / 2.0) {
                continue;
            }
            SCOPED_TRACE(testing::Message() << rate << " Hz, tone " << hz);
            const std::vector<float> p = loudnessOfSamples(tone(2 * rate, hz, rate), rate);
            EXPECT_NEAR(decibels(meanFrom(p, 50)), formulaDb(hz, rate), 0.01);
        }
    }
}

/// The coefficients that ITU-R BS.1770 prints for 48 kHz, cited from memory, against the formulas of the ADR.
TEST(LoudnessMeterTest, AgreesWithTheCoefficientsOfTheStandardAt48kHz) {
    for (const double hz : {100.0, 10000.0}) {
        const std::complex<double> z = std::polar(1.0, -2.0 * std::numbers::pi * hz / 48000.0);
        const std::complex<double> shelf =
            (1.53512485958697 - 2.69169618940638 * z + 1.19839281085285 * z * z) /
            (1.0 - 1.69065929318241 * z + 0.73248077421585 * z * z);
        const std::complex<double> highPass =
            (1.0 - 2.0 * z + z * z) / (1.0 - 1.99004745483398 * z + 0.99007225036621 * z * z);
        const std::vector<float> p = loudnessOfSamples(tone(96000, hz, 48000), 48000);
        EXPECT_NEAR(decibels(meanFrom(p, 50)), decibels(0.5 * std::norm(shelf * highPass)), 0.01) << hz;
    }
}

TEST(LoudnessMeterTest, GivesOneNumberForEach10ms) {
    EXPECT_TRUE(loudnessOfSamples({}, 48000).empty());
    EXPECT_EQ(loudnessOfSamples(std::vector<float>(1, 0.0f), 48000).size(), 1u);
    EXPECT_EQ(loudnessOfSamples(std::vector<float>(4800, 0.0f), 48000).size(), 10u);
    EXPECT_EQ(loudnessOfSamples(std::vector<float>(4801, 0.0f), 48000).size(), 11u);
    EXPECT_EQ(loudnessOfSamples(std::vector<float>(4410, 0.0f), 44100).size(), 10u);
    EXPECT_EQ(loudnessOfSamples(std::vector<float>(4411, 0.0f), 44100).size(), 11u);
    EXPECT_EQ(loudnessOfSamples(std::vector<float>(2210, 0.0f), 22050).size(), 10u);  // 221 frames a block
    EXPECT_EQ(loudnessOfSamples(std::vector<float>(2211, 0.0f), 22050).size(), 11u);
}

TEST(LoudnessMeterTest, SilenceHasNoEnergy) {
    for (const float p : loudnessOfSamples(std::vector<float>(48000, 0.0f), 48000)) {
        ASSERT_EQ(p, 0.0f);
    }
}

TEST(LoudnessMeterTest, TheLastBlockIsTheMeanOfItsOwnFrames) {
    // 100 whole blocks and half of one, of a tone with whole periods in each.
    const std::vector<float> p = loudnessOfSamples(tone(48240, 1000.0, 48000), 48000);
    ASSERT_EQ(p.size(), 101u);
    EXPECT_NEAR(decibels(static_cast<double>(p.back())), decibels(static_cast<double>(p[99])), 0.01);
}

TEST(LoudnessMeterTest, ReadsALongSoundInBlocksAndKeepsTheFiltersBetweenThem) {
    MemorySource source(tone(480000, 100.0, 48000));  // one period in each block
    const std::vector<float> p = loudnessOf(source, 48000);

    EXPECT_LE(source.largestRead(), 65536u);
    ASSERT_EQ(p.size(), 1000u);
    for (std::size_t k = 50; k < p.size(); ++k) {
        ASSERT_NEAR(p[k], p[50], 1e-4f * p[50]) << k;
    }
}

TEST(LoudnessMeterTest, ThrowsWhatReadingThrows) {
    FailingSource source;
    EXPECT_THROW(static_cast<void>(loudnessOf(source, 48000)), std::runtime_error);
}

TEST(LoudnessMeterTest, RefusesARateUnderThatOfAFile) {
    MemorySource source(std::vector<float>(100, 0.0f));
    EXPECT_THROW(static_cast<void>(loudnessOf(source, 0)), std::invalid_argument);
    EXPECT_THROW(static_cast<void>(loudnessOf(source, 7999)), std::invalid_argument);
}

}  // namespace
}  // namespace muffledduck::edit
