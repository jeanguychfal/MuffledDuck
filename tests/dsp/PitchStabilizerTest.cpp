#include "muffledduck/dsp/NoteMath.hpp"
#include "muffledduck/dsp/PitchStabilizer.hpp"

#include <gtest/gtest.h>

namespace muffledduck::dsp {
namespace {

PitchEstimate voiced(double frequencyHz) {
    return {true, static_cast<float>(frequencyHz), 0.95f, 0.1f};
}

PitchEstimate unvoiced() {
    return {false, 0.0f, 0.2f, 0.1f};
}

double atMidi(double midi) {
    return frequencyFromMidi(midi);
}

TEST(PitchStabilizer, ShowsTheNoteAndCents) {
    PitchStabilizer stabilizer;
    const StableReading reading = stabilizer.update(voiced(atMidi(69.03)));
    EXPECT_TRUE(reading.hasPitch);
    EXPECT_EQ(reading.midi, 69);
    EXPECT_NEAR(reading.cents, 3.0, 0.01);
}

TEST(PitchStabilizer, MedianRemovesASingleOctaveJump) {
    PitchStabilizer stabilizer;
    for (int i = 0; i < 4; ++i) {
        (void)stabilizer.update(voiced(440.0));
    }
    // One bad frame an octave up restarts nothing visible: the jump resets the median,
    // but the next good frame jumps back and the note shown returns at once.
    (void)stabilizer.update(voiced(880.0));
    const StableReading reading = stabilizer.update(voiced(440.0));
    EXPECT_EQ(reading.midi, 69);
}

TEST(PitchStabilizer, SmallOutlierIsFilteredOut) {
    PitchStabilizer stabilizer;
    for (int i = 0; i < 4; ++i) {
        (void)stabilizer.update(voiced(440.0));
    }
    const StableReading reading = stabilizer.update(voiced(atMidi(69.4)));  // within the restart limit
    EXPECT_NEAR(reading.frequencyHz, 440.0, 1e-3);
}

TEST(PitchStabilizer, HysteresisKeepsTheNoteBetweenTwoNotes) {
    StabilizerSettings settings;
    settings.medianLength = 1;  // test the hysteresis alone
    PitchStabilizer stabilizer(settings);
    EXPECT_EQ(stabilizer.update(voiced(atMidi(69.45))).midi, 69);
    // 69.55 is nearer to 70, but within 50 + 15 cents of 69: stays on A4, reads +55 cents.
    const StableReading held = stabilizer.update(voiced(atMidi(69.55)));
    EXPECT_EQ(held.midi, 69);
    EXPECT_NEAR(held.cents, 55.0, 0.01);
    // Past 65 cents it switches to A#4.
    const StableReading switched = stabilizer.update(voiced(atMidi(69.70)));
    EXPECT_EQ(switched.midi, 70);
    EXPECT_NEAR(switched.cents, -30.0, 0.01);
}

TEST(PitchStabilizer, HoldsTheReadingThroughShortGapsThenClears) {
    StabilizerSettings settings;
    settings.holdFrames = 3;
    PitchStabilizer stabilizer(settings);
    (void)stabilizer.update(voiced(440.0));
    for (int i = 0; i < 3; ++i) {
        EXPECT_TRUE(stabilizer.update(unvoiced()).hasPitch);
    }
    EXPECT_FALSE(stabilizer.update(unvoiced()).hasPitch);
}

TEST(PitchStabilizer, A4SettingChangesTheCents) {
    PitchStabilizer stabilizer;
    stabilizer.setA4Hz(442.0);
    const StableReading reading = stabilizer.update(voiced(440.0));
    EXPECT_EQ(reading.midi, 69);
    EXPECT_NEAR(reading.cents, -7.85, 0.01);
}

TEST(PitchStabilizer, NewNoteShowsImmediately) {
    PitchStabilizer stabilizer;
    for (int i = 0; i < 5; ++i) {
        (void)stabilizer.update(voiced(440.0));
    }
    EXPECT_EQ(stabilizer.update(voiced(atMidi(64))).midi, 64);
}

}  // namespace
}  // namespace muffledduck::dsp
