#include "muffledduck/dsp/NoteMath.hpp"
#include "muffledduck/dsp/SignalGenerator.hpp"
#include "muffledduck/dsp/YinPitchDetector.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <stdexcept>
#include <vector>

namespace muffledduck::dsp {
namespace {

constexpr double kSampleRate = 48000.0;

YinSettings guitarSettings() {
    return {kSampleRate, 2048, 60.0, 1500.0};
}

YinSettings pianoSettings() {
    return {kSampleRate, 4096, 26.0, 4400.0};
}

/// Runs the detector on a frame taken 0.1 s into the signal (past any start-up transient).
PitchEstimate detectOn(const SignalSpec& spec, const YinSettings& settings) {
    const std::size_t offset = static_cast<std::size_t>(0.1 * kSampleRate);
    const std::vector<float> samples = generateSignal(spec, kSampleRate, offset + settings.windowSize);
    YinPitchDetector detector(settings);
    return detector.detect(samples);
}

double centsError(const PitchEstimate& estimate, double expectedHz) {
    return centsBetween(estimate.frequencyHz, expectedHz);
}

TEST(YinPitchDetector, PureA440IsWithinOneCent) {
    const PitchEstimate estimate = detectOn(SignalSpec::sine(440.0), guitarSettings());
    ASSERT_TRUE(estimate.voiced);
    EXPECT_NEAR(centsError(estimate, 440.0), 0.0, 1.0);
    EXPECT_GT(estimate.confidence, 0.95f);
    const NotePosition note = nearestNote(estimate.frequencyHz);
    EXPECT_EQ(noteName(note.midi), "A4");
}

TEST(YinPitchDetector, SevenCentsSharpReadsPlusSeven) {
    const PitchEstimate estimate = detectOn(SignalSpec::sine(440.0, 0.5f, 7.0), guitarSettings());
    ASSERT_TRUE(estimate.voiced);
    const NotePosition note = nearestNote(estimate.frequencyHz);
    EXPECT_EQ(note.midi, 69);
    EXPECT_NEAR(note.cents, 7.0, 1.0);
}

TEST(YinPitchDetector, DetuneSweepStaysWithinOneCent) {
    for (const double detune : {-45.0, -20.0, -3.0, 0.0, 12.0, 33.0, 49.0}) {
        const SignalSpec spec = SignalSpec::sine(196.0, 0.5f, detune);
        const PitchEstimate estimate = detectOn(spec, guitarSettings());
        ASSERT_TRUE(estimate.voiced) << detune;
        EXPECT_NEAR(centsError(estimate, spec.effectiveFrequencyHz()), 0.0, 1.0) << detune;
    }
}

TEST(YinPitchDetector, HarmonicRichSignalWithWeakFundamentalKeepsTheOctave) {
    // The 2nd and 3rd harmonics are much louder than the fundamental: a naive peak picker would
    // read an octave (or a twelfth) too high.
    SignalSpec spec = SignalSpec::sine(110.0);
    spec.shape = SignalSpec::Shape::Harmonics;
    spec.partials = {0.2f, 1.0f, 0.8f, 0.5f, 0.3f};
    const PitchEstimate estimate = detectOn(spec, guitarSettings());
    ASSERT_TRUE(estimate.voiced);
    EXPECT_NEAR(centsError(estimate, 110.0), 0.0, 2.0);
}

TEST(YinPitchDetector, NoiseHasNoPitch) {
    const PitchEstimate estimate = detectOn(SignalSpec::noise(0.5f, 7), guitarSettings());
    EXPECT_FALSE(estimate.voiced);
    EXPECT_LT(estimate.confidence, 0.85f);
}

TEST(YinPitchDetector, SilenceHasNoPitch) {
    const PitchEstimate estimate = detectOn(SignalSpec::silence(), guitarSettings());
    EXPECT_FALSE(estimate.voiced);
    EXPECT_EQ(estimate.confidence, 0.0f);
    EXPECT_EQ(estimate.rms, 0.0f);
}

TEST(YinPitchDetector, VeryQuietSignalIsTreatedAsSilence) {
    const PitchEstimate estimate = detectOn(SignalSpec::sine(440.0, 0.0005f), guitarSettings());
    EXPECT_FALSE(estimate.voiced);
}

TEST(YinPitchDetector, GuitarLowE2) {
    const PitchEstimate estimate = detectOn(SignalSpec::guitarLike(82.41), guitarSettings());
    ASSERT_TRUE(estimate.voiced);
    EXPECT_NEAR(centsError(estimate, 82.41), 0.0, 2.0);
    EXPECT_EQ(noteName(nearestNote(estimate.frequencyHz).midi), "E2");
}

TEST(YinPitchDetector, PianoTopC8) {
    const PitchEstimate estimate = detectOn(SignalSpec::sine(4186.01), pianoSettings());
    ASSERT_TRUE(estimate.voiced);
    EXPECT_NEAR(centsError(estimate, 4186.01), 0.0, 3.0);
    EXPECT_EQ(noteName(nearestNote(estimate.frequencyHz).midi), "C8");
}

TEST(YinPitchDetector, PianoBottomA0) {
    const PitchEstimate estimate = detectOn(SignalSpec::pianoLike(27.5), pianoSettings());
    ASSERT_TRUE(estimate.voiced);
    EXPECT_EQ(noteName(nearestNote(estimate.frequencyHz).midi), "A0");
    EXPECT_NEAR(centsError(estimate, 27.5), 0.0, 10.0);  // stretched partials pull it slightly
}

TEST(YinPitchDetector, InstrumentLikeSignalsGiveTheRightNote) {
    struct Case {
        SignalSpec spec;
        YinSettings settings;
        const char* note;
    };
    const std::vector<Case> cases{
        {SignalSpec::guitarLike(110.0), guitarSettings(), "A2"},
        {SignalSpec::guitarLike(329.63), guitarSettings(), "E4"},
        {SignalSpec::saxLike(103.83), {kSampleRate, 2048, 90.0, 1100.0}, "G#2"},  // tenor's lowest concert note
        {SignalSpec::saxLike(261.63), {kSampleRate, 2048, 90.0, 1100.0}, "C4"},
        {SignalSpec::pianoLike(261.63), pianoSettings(), "C4"},
        {SignalSpec::pianoLike(1760.0), pianoSettings(), "A6"},
    };
    for (const Case& c : cases) {
        const PitchEstimate estimate = detectOn(c.spec, c.settings);
        ASSERT_TRUE(estimate.voiced) << c.note;
        EXPECT_EQ(noteName(nearestNote(estimate.frequencyHz).midi), c.note);
    }
}

TEST(YinPitchDetector, FftDifferenceMatchesTheDirectFormula) {
    const YinSettings settings = guitarSettings();
    const std::vector<float> samples = generateSignal(SignalSpec::saxLike(196.0), kSampleRate, settings.windowSize);
    YinPitchDetector detector(settings);
    (void)detector.detect(samples);

    std::vector<float> direct(detector.difference().size());
    YinPitchDetector::directDifference(samples, settings.windowSize / 2, direct);
    float largest = 0.0f;
    for (const float value : direct) {
        largest = std::max(largest, value);
    }
    for (std::size_t tau = 0; tau < direct.size(); ++tau) {
        EXPECT_NEAR(detector.difference()[tau], direct[tau], 1e-4f * largest) << "tau " << tau;
    }
}

TEST(YinPitchDetector, ShortFrameGivesNoPitch) {
    YinPitchDetector detector(guitarSettings());
    const std::vector<float> samples(100, 0.5f);
    EXPECT_FALSE(detector.detect(samples).voiced);
}

TEST(YinPitchDetector, RejectsWindowsTooShortForTheLowestNote) {
    YinPitchDetector detector;
    EXPECT_THROW(detector.prepare({kSampleRate, 1024, 30.0, 1000.0}), std::invalid_argument);
    EXPECT_THROW(detector.prepare({kSampleRate, 1000, 100.0, 1000.0}), std::invalid_argument);
    EXPECT_NO_THROW(detector.prepare({kSampleRate, 1024, 100.0, 1000.0}));
}

}  // namespace
}  // namespace muffledduck::dsp
