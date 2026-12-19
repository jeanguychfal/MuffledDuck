#include "muffledduck/dsp/NoteMath.hpp"
#include "muffledduck/dsp/SignalGenerator.hpp"
#include "muffledduck/profiles/InstrumentProfile.hpp"

#include <gtest/gtest.h>

#include <cmath>
#include <tuple>
#include <utility>
#include <vector>

namespace muffledduck::profiles {
namespace {

TEST(InstrumentProfile, TenorSaxWrittenD5IsConcertC4) {
    const InstrumentProfile& sax = profileFor(InstrumentId::TenorSax);
    EXPECT_EQ(concertMidi(sax, 74), 60);  // written D5 -> concert C4: a major ninth down
    EXPECT_EQ(writtenMidi(sax, 60), 74);
    EXPECT_EQ(dsp::noteName(writtenMidi(sax, 60)), "D5");
    // Lowest written note B-flat 3 sounds as concert A-flat 2.
    EXPECT_EQ(dsp::noteName(concertMidi(sax, 58)), "G#2");
    EXPECT_NEAR(dsp::frequencyFromMidi(concertMidi(sax, 58)), sax.lowestHz, 0.01);
}

TEST(InstrumentProfile, GuitarAndPianoDoNotTranspose) {
    EXPECT_EQ(writtenMidi(profileFor(InstrumentId::Guitar), 64), 64);
    EXPECT_EQ(writtenMidi(profileFor(InstrumentId::Piano), 21), 21);
}

TEST(InstrumentProfile, OnlyPianoSkipsTuningAdvice) {
    EXPECT_TRUE(profileFor(InstrumentId::Guitar).givesTuningAdvice);
    EXPECT_TRUE(profileFor(InstrumentId::TenorSax).givesTuningAdvice);
    EXPECT_FALSE(profileFor(InstrumentId::Piano).givesTuningAdvice);
    EXPECT_TRUE(profileFor(InstrumentId::Guitar).showsGuitarStrings);
}

class EveryProfileAndRate : public ::testing::TestWithParam<std::tuple<InstrumentId, double>> {};

TEST_P(EveryProfileAndRate, WindowCoversTheLowestNote) {
    const auto [id, sampleRate] = GetParam();
    const InstrumentProfile& profile = profileFor(id);
    const dsp::YinSettings settings = yinSettingsFor(profile, sampleRate);
    // Half the window must hold the longest period YIN searches for.
    EXPECT_GT(static_cast<double>(settings.windowSize) / 2.0, sampleRate / profile.minDetectHz);
    EXPECT_LT(profile.minDetectHz, profile.lowestHz);
    EXPECT_GT(profile.maxDetectHz, profile.highestHz);
    // The detector accepts these settings.
    dsp::YinPitchDetector detector;
    EXPECT_NO_THROW(detector.prepare(settings));
}

TEST_P(EveryProfileAndRate, DetectsTheLowestNote) {
    const auto [id, sampleRate] = GetParam();
    const InstrumentProfile& profile = profileFor(id);
    const dsp::YinSettings settings = yinSettingsFor(profile, sampleRate);
    const std::vector<float> samples =
        dsp::generateSignal(dsp::SignalSpec::sine(profile.lowestHz), sampleRate, settings.windowSize);
    dsp::YinPitchDetector detector(settings);
    const dsp::PitchEstimate estimate = detector.detect(samples);
    ASSERT_TRUE(estimate.voiced);
    EXPECT_NEAR(dsp::centsBetween(estimate.frequencyHz, profile.lowestHz), 0.0, 2.0);
}

INSTANTIATE_TEST_SUITE_P(Profiles, EveryProfileAndRate,
                         ::testing::Combine(::testing::ValuesIn(kAllInstruments),
                                            ::testing::Values(16000.0, 44100.0, 48000.0, 96000.0)));

TEST(InstrumentProfile, WindowSizesAt48k) {
    EXPECT_EQ(windowSizeFor(profileFor(InstrumentId::Guitar), 48000.0), 2048u);
    EXPECT_EQ(windowSizeFor(profileFor(InstrumentId::TenorSax), 48000.0), 2048u);
    EXPECT_EQ(windowSizeFor(profileFor(InstrumentId::Piano), 48000.0), 4096u);
    EXPECT_EQ(windowSizeFor(profileFor(InstrumentId::Guitar), 44100.0), 2048u);
}

TEST(InstrumentProfile, KeysRoundTrip) {
    for (const InstrumentId id : kAllInstruments) {
        EXPECT_EQ(instrumentFromKey(profileFor(id).key), id);
    }
    EXPECT_FALSE(instrumentFromKey("banjo").has_value());
}

TEST(GuitarStrings, MatchesEachOpenString) {
    const std::vector<std::pair<double, int>> cases{{82.41, 6}, {110.0, 5}, {146.83, 4}, {196.0, 3}, {246.94, 2}, {329.63, 1}};
    for (const auto& [frequency, stringNumber] : cases) {
        const GuitarStringMatch match = nearestGuitarString(frequency, 440.0);
        EXPECT_EQ(match.stringNumber, stringNumber) << frequency;
        EXPECT_NEAR(match.cents, 0.0, 1.0) << frequency;
    }
}

TEST(GuitarStrings, ReportsHowFarOffTheStringIs) {
    // A string tuned to 107 Hz is the A string, about 48 cents flat.
    const GuitarStringMatch match = nearestGuitarString(107.0, 440.0);
    EXPECT_EQ(match.stringNumber, 5);
    EXPECT_NEAR(match.cents, -47.8, 0.2);
}

TEST(GuitarStrings, OnlyNotesNearAStringAreTreatedAsTuning) {
    EXPECT_TRUE(isTuningString(nearestGuitarString(107.0, 440.0)));    // A string, 48 cents flat
    EXPECT_FALSE(isTuningString(nearestGuitarString(440.0, 440.0)));   // A4: 5 semitones above high E
    EXPECT_FALSE(isTuningString(nearestGuitarString(130.81, 440.0)));  // C3: fretted, 3 semitones off
}

TEST(GuitarStrings, FollowsTheA4Setting) {
    const GuitarStringMatch match = nearestGuitarString(110.0, 442.0);
    EXPECT_EQ(match.stringNumber, 5);
    EXPECT_NEAR(match.cents, -7.85, 0.01);
}

TEST(A4Setting, IsClamped) {
    EXPECT_EQ(clampA4(440.0), 440.0);
    EXPECT_EQ(clampA4(400.0), kMinA4Hz);
    EXPECT_EQ(clampA4(500.0), kMaxA4Hz);
    EXPECT_EQ(clampA4(std::nan("")), 440.0);
}

}  // namespace
}  // namespace muffledduck::profiles
