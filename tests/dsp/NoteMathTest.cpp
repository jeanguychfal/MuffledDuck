#include "muffledduck/dsp/NoteMath.hpp"

#include <gtest/gtest.h>

#include <cmath>

namespace muffledduck::dsp {
namespace {

TEST(NoteMath, ReferencePoints) {
    EXPECT_DOUBLE_EQ(midiFromFrequency(440.0), 69.0);
    EXPECT_NEAR(frequencyFromMidi(60), 261.6256, 1e-4);
    EXPECT_NEAR(frequencyFromMidi(40), 82.4069, 1e-4);   // E2, guitar low string
    EXPECT_NEAR(frequencyFromMidi(108), 4186.009, 1e-3);  // C8, top of the piano
    EXPECT_NEAR(frequencyFromMidi(21), 27.5, 1e-9);       // A0, bottom of the piano
}

TEST(NoteMath, CentsFormula) {
    EXPECT_NEAR(centsBetween(880.0, 440.0), 1200.0, 1e-9);
    EXPECT_NEAR(centsBetween(440.0 * std::pow(2.0, 7.0 / 1200.0), 440.0), 7.0, 1e-9);
}

TEST(NoteMath, NearestNoteAndCents) {
    const NotePosition sharp = nearestNote(443.0);
    EXPECT_EQ(sharp.midi, 69);
    EXPECT_NEAR(sharp.cents, 11.76, 0.01);

    const NotePosition flat = nearestNote(frequencyFromMidi(64 - 0.3));
    EXPECT_EQ(flat.midi, 64);
    EXPECT_NEAR(flat.cents, -30.0, 1e-6);
}

TEST(NoteMath, A4SettingShiftsTheCents) {
    // A 440 Hz tone is 7.85 cents flat when the orchestra tunes to 442.
    const NotePosition note = nearestNote(440.0, 442.0);
    EXPECT_EQ(note.midi, 69);
    EXPECT_NEAR(note.cents, -7.85, 0.01);
    EXPECT_NEAR(frequencyFromMidi(69, 442.0), 442.0, 1e-9);
}

TEST(NoteMath, Names) {
    EXPECT_EQ(noteName(69), "A4");
    EXPECT_EQ(noteName(60), "C4");
    EXPECT_EQ(noteName(59), "B3");
    EXPECT_EQ(noteName(61), "C#4");
    EXPECT_EQ(noteName(21), "A0");
    EXPECT_EQ(noteName(108), "C8");
    EXPECT_EQ(noteName(0), "C-1");
    EXPECT_EQ(octaveOf(-1), -2);
    EXPECT_EQ(pitchClassName(-1), "B");
}

}  // namespace
}  // namespace muffledduck::dsp
