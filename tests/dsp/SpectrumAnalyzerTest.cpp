#include "muffledduck/dsp/SignalGenerator.hpp"
#include "muffledduck/dsp/SpectrumAnalyzer.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <array>
#include <vector>

namespace muffledduck::dsp {
namespace {

constexpr double kSampleRate = 48000.0;
constexpr std::size_t kSize = 4096;

TEST(SpectrumAnalyzer, SineAtABinCentrePeaksInThatBinAtItsLevel) {
    SpectrumAnalyzer analyzer(kSize, kSampleRate);
    const double binHz = analyzer.binHz();
    const double frequency = 100.0 * binHz;  // exactly bin 100
    analyzer.analyze(generateSignal(SignalSpec::sine(frequency, 0.5f), kSampleRate, kSize));

    const std::span<const float> db = analyzer.magnitudesDb();
    ASSERT_EQ(db.size(), kSize / 2 + 1);
    const std::size_t loudest = static_cast<std::size_t>(std::max_element(db.begin(), db.end()) - db.begin());
    EXPECT_EQ(loudest, 100u);
    EXPECT_NEAR(db[100], -6.02f, 0.05f);  // amplitude 0.5 = -6 dBFS
    EXPECT_LT(db[200], -80.0f);           // far away: only leakage
}

TEST(SpectrumAnalyzer, SilenceIsAtTheFloor) {
    SpectrumAnalyzer analyzer(1024, kSampleRate);
    analyzer.analyze(std::vector<float>(1024, 0.0f));
    for (const float value : analyzer.magnitudesDb()) {
        EXPECT_EQ(value, SpectrumAnalyzer::kFloorDb);
    }
}

TEST(SpectrumAnalyzer, FindsTheHarmonicsLoudestFirst) {
    SpectrumAnalyzer analyzer(kSize, kSampleRate);
    SignalSpec spec = SignalSpec::sine(220.0);
    spec.shape = SignalSpec::Shape::Harmonics;
    spec.partials = {1.0f, 0.5f, 0.25f};
    analyzer.analyze(generateSignal(spec, kSampleRate, kSize));

    std::array<SpectrumPeak, 3> peaks{};
    ASSERT_EQ(analyzer.findPeaks(peaks, -60.0f), 3u);
    EXPECT_NEAR(peaks[0].frequencyHz, 220.0f, 2.0f);
    EXPECT_NEAR(peaks[1].frequencyHz, 440.0f, 2.0f);
    EXPECT_NEAR(peaks[2].frequencyHz, 660.0f, 2.0f);
    EXPECT_NEAR(peaks[0].levelDb - peaks[1].levelDb, 6.0f, 1.0f);
    EXPECT_NEAR(analyzer.levelAtDb(440.0), peaks[1].levelDb, 1.5f);
    EXPECT_EQ(analyzer.levelAtDb(30000.0), SpectrumAnalyzer::kFloorDb);
}

TEST(SpectrumAnalyzer, LogBandsCoverTheRange) {
    SpectrumAnalyzer analyzer(kSize, kSampleRate);
    analyzer.analyze(generateSignal(SignalSpec::sine(1000.0, 0.5f), kSampleRate, kSize));
    std::array<float, 100> bands{};
    analyzer.toLogBands(bands, 20.0, 20000.0);
    // 1 kHz sits at log(1000/20)/log(1000) = 56.6 % of the axis.
    const std::size_t loudest = static_cast<std::size_t>(std::max_element(bands.begin(), bands.end()) - bands.begin());
    EXPECT_NEAR(static_cast<double>(loudest), 56.0, 1.0);
    EXPECT_GT(bands[loudest], -8.0f);
    EXPECT_LT(bands[10], -60.0f);
}

}  // namespace
}  // namespace muffledduck::dsp
