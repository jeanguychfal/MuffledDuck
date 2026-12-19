#include "muffledduck/dsp/Fft.hpp"
#include "muffledduck/dsp/SignalGenerator.hpp"

#include <gtest/gtest.h>

#include <pocketfft_hdronly.h>

#include <cmath>
#include <complex>
#include <cstdint>
#include <numbers>
#include <stdexcept>
#include <vector>

namespace muffledduck::dsp {
namespace {

std::vector<std::complex<float>> randomSignal(std::size_t size, std::uint32_t seed) {
    const std::vector<float> re = generateSignal(SignalSpec::noise(1.0f, seed), 48000.0, size);
    const std::vector<float> im = generateSignal(SignalSpec::noise(1.0f, seed + 7), 48000.0, size);
    std::vector<std::complex<float>> result(size);
    for (std::size_t i = 0; i < size; ++i) {
        result[i] = {re[i], im[i]};
    }
    return result;
}

std::vector<std::complex<float>> pocketfftForward(const std::vector<std::complex<float>>& input) {
    std::vector<std::complex<float>> output(input.size());
    const pocketfft::shape_t shape{input.size()};
    const pocketfft::stride_t stride{static_cast<std::ptrdiff_t>(sizeof(std::complex<float>))};
    pocketfft::c2c(shape, stride, stride, {0}, pocketfft::FORWARD, input.data(), output.data(), 1.0f);
    return output;
}

double maxAbs(const std::vector<std::complex<float>>& values) {
    double result = 0.0;
    for (const std::complex<float>& value : values) {
        result = std::max(result, static_cast<double>(std::abs(value)));
    }
    return result;
}

class FftSizes : public ::testing::TestWithParam<std::size_t> {};

TEST_P(FftSizes, MatchesPocketfft) {
    const std::size_t size = GetParam();
    const std::vector<std::complex<float>> input = randomSignal(size, 3);
    std::vector<std::complex<float>> ours = input;
    Fft fft(size);
    fft.forward(ours);
    const std::vector<std::complex<float>> reference = pocketfftForward(input);

    // Relative to the largest bin: float rounding grows slowly (log N) with size.
    const double scale = maxAbs(reference);
    for (std::size_t k = 0; k < size; ++k) {
        EXPECT_NEAR(std::abs(ours[k] - reference[k]) / scale, 0.0, 1e-5) << "bin " << k;
    }
}

TEST_P(FftSizes, InverseRestoresTheSignal) {
    const std::size_t size = GetParam();
    const std::vector<std::complex<float>> input = randomSignal(size, 11);
    std::vector<std::complex<float>> data = input;
    Fft fft(size);
    fft.forward(data);
    fft.inverse(data);
    for (std::size_t i = 0; i < size; ++i) {
        EXPECT_NEAR(data[i].real(), input[i].real(), 1e-5);
        EXPECT_NEAR(data[i].imag(), input[i].imag(), 1e-5);
    }
}

TEST_P(FftSizes, ParsevalEnergyIsPreserved) {
    const std::size_t size = GetParam();
    const std::vector<std::complex<float>> input = randomSignal(size, 5);
    std::vector<std::complex<float>> spectrum = input;
    Fft(size).forward(spectrum);

    double timeEnergy = 0.0;
    double frequencyEnergy = 0.0;
    for (std::size_t i = 0; i < size; ++i) {
        timeEnergy += std::norm(std::complex<double>(input[i]));
        frequencyEnergy += std::norm(std::complex<double>(spectrum[i]));
    }
    // sum |x|^2 = (1/N) sum |X|^2
    EXPECT_NEAR(frequencyEnergy / static_cast<double>(size) / timeEnergy, 1.0, 1e-5);
}

INSTANTIATE_TEST_SUITE_P(PowersOfTwo, FftSizes, ::testing::Values(2, 4, 8, 64, 1024, 8192));

TEST(Fft, MatchesNaiveDftOnASmallInput) {
    constexpr std::size_t kSize = 16;
    const std::vector<std::complex<float>> input = randomSignal(kSize, 9);
    std::vector<std::complex<float>> ours = input;
    Fft(kSize).forward(ours);
    for (std::size_t k = 0; k < kSize; ++k) {
        std::complex<double> sum = 0.0;
        for (std::size_t n = 0; n < kSize; ++n) {
            const double angle = -2.0 * std::numbers::pi * static_cast<double>(k * n) / static_cast<double>(kSize);
            sum += std::complex<double>(input[n]) * std::polar(1.0, angle);
        }
        EXPECT_NEAR(ours[k].real(), sum.real(), 1e-4);
        EXPECT_NEAR(ours[k].imag(), sum.imag(), 1e-4);
    }
}

TEST(Fft, ImpulseGivesAFlatSpectrum) {
    std::vector<std::complex<float>> data(32, {0.0f, 0.0f});
    data[0] = {1.0f, 0.0f};
    Fft(32).forward(data);
    for (const std::complex<float>& value : data) {
        EXPECT_NEAR(value.real(), 1.0f, 1e-6);
        EXPECT_NEAR(value.imag(), 0.0f, 1e-6);
    }
}

TEST(Fft, RejectsSizesThatAreNotPowersOfTwo) {
    Fft fft;
    EXPECT_THROW(fft.prepare(0), std::invalid_argument);
    EXPECT_THROW(fft.prepare(1), std::invalid_argument);
    EXPECT_THROW(fft.prepare(48), std::invalid_argument);
}

TEST(Fft, NextPowerOfTwo) {
    EXPECT_EQ(Fft::nextPowerOfTwo(0), 1u);
    EXPECT_EQ(Fft::nextPowerOfTwo(1), 1u);
    EXPECT_EQ(Fft::nextPowerOfTwo(1000), 1024u);
    EXPECT_EQ(Fft::nextPowerOfTwo(1024), 1024u);
    EXPECT_EQ(Fft::nextPowerOfTwo(1025), 2048u);
}

}  // namespace
}  // namespace muffledduck::dsp
