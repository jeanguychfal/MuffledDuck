#include "PitchPath.hpp"

#include "support/MelodySynth.hpp"
#include "support/PitchMeter.hpp"

#include <gtest/gtest.h>

#include <array>
#include <cmath>
#include <cstdio>
#include <numbers>
#include <string>
#include <vector>

namespace {

using muffledduck::test::MelodyNote;
using muffledduck::test::MemorySound;
using muffledduck::tune::PathFrame;
using muffledduck::tune::PitchPath;

using Synth = std::vector<float> (*)(std::span<const MelodyNote>, double, double);

std::vector<float> voice(std::span<const MelodyNote> notes, double sampleRate, double seconds) {
    return muffledduck::test::synthVoice(notes, sampleRate, seconds);
}

std::vector<float> sax(std::span<const MelodyNote> notes, double sampleRate, double seconds) {
    return muffledduck::test::synthSax(notes, sampleRate, seconds);
}

std::vector<float> guitar(std::span<const MelodyNote> notes, double sampleRate, double seconds) {
    return muffledduck::test::synthGuitar(notes, sampleRate, seconds);
}

struct Path {
    std::vector<PathFrame> frames;
    std::uint32_t hop = 0;
};

Path findPath(std::vector<float> samples, std::uint32_t sampleRate) {
    MemorySound sound(std::move(samples));
    PitchPath path(sound, sampleRate);
    while (!path.readFrames()) {
    }
    path.findPath();
    return {{path.frames().begin(), path.frames().end()}, path.hop()};
}

double midiOf(float period, double sampleRate) { return 69.0 + 12.0 * std::log2(sampleRate / period / 440.0); }

TEST(PitchMeter, IsRightOnEverySyntheticSound) {
    constexpr std::array<Synth, 3> kSounds{voice, sax, guitar};
    for (const double rate : {8000.0, 44100.0, 48000.0, 96000.0}) {
        for (std::size_t s = 0; s < kSounds.size(); ++s) {
            for (const double midi : {40.3, 45.0, 57.2, 68.6, 76.4}) {
                const std::array<MelodyNote, 1> notes{{{0.1, 0.6, midi}}};
                const std::vector<float> samples = kSounds[s](notes, rate, 0.7);
                const double off = muffledduck::test::meanCentsOff(samples, rate, midi, 0.18, 0.52);
                EXPECT_LE(std::fabs(off), 5.0) << "sound " << s << ", " << rate << " Hz, note " << midi;
            }
        }
    }
}

TEST(PitchPath, HasNoOctaveErrorForFiveVowelsFromE2ToBFlat5) {
    struct Vowel {
        char name;
        std::array<double, 4> formants;
    };
    constexpr std::array<Vowel, 5> kVowels{{{'a', {730, 1090, 2440, 3400}},
                                            {'e', {530, 1840, 2480, 3500}},
                                            {'i', {270, 2290, 3010, 3600}},
                                            {'o', {450, 800, 2500, 3400}},
                                            {'u', {300, 870, 2240, 3300}}}};
    constexpr std::uint32_t kRate = 48000;
    for (const Vowel& vowel : kVowels) {
        for (int key = 40; key <= 82; ++key) {
            const double midi = key + 0.3;
            const std::array<MelodyNote, 1> notes{{{0.05, 0.35, midi}}};
            muffledduck::test::VoiceSettings settings;
            settings.formants = vowel.formants;
            const Path path = findPath(muffledduck::test::synthVoice(notes, kRate, 0.4, settings), kRate);
            for (std::size_t k = 8; k <= 32; ++k) {
                const PathFrame& frame = path.frames[k];
                ASSERT_GT(frame.period, 0.0f) << vowel.name << ", note " << midi << ", frame " << k;
                ASSERT_NEAR(midiOf(frame.period, kRate), midi, 1.0) << vowel.name << ", note " << midi << ", " << k;
            }
        }
    }
}

TEST(PitchPath, FollowsAToneAtAnyRate) {
    for (const std::uint32_t rate : {8000u, 11025u, 22050u, 44100u, 48000u, 96000u, 192000u}) {
        const std::array<MelodyNote, 1> notes{{{0.1, 1.6, 57.0}}};  // longer than one step of frames
        const Path path = findPath(muffledduck::test::synthSax(notes, rate, 1.7), rate);
        EXPECT_NEAR(static_cast<double>(path.hop) / rate, 0.010, 0.0001) << rate;
        for (std::size_t k = 15; k <= 155; ++k) {
            ASSERT_GT(path.frames[k].period, 0.0f) << rate << " Hz, frame " << k;
            ASSERT_NEAR(midiOf(path.frames[k].period, rate), 57.0, 0.2) << rate << " Hz, frame " << k;
        }
        EXPECT_EQ(path.frames[2].period, 0.0f) << rate;
    }
}

TEST(PitchPath, FindsNoNoteInSilence) {
    const Path path = findPath(std::vector<float>(96000, 0.0f), 48000);
    for (const PathFrame& frame : path.frames) {
        ASSERT_EQ(frame.period, 0.0f);
        ASSERT_EQ(frame.numCandidates, 0u);
    }
}

TEST(PitchPath, FindsNoNoteInASoundShorterThanAFrame) {
    for (const std::size_t size : {0u, 1u, 100u}) {
        const Path path = findPath(std::vector<float>(size, 0.3f), 48000);
        ASSERT_EQ(path.frames.size(), 1u);
        EXPECT_EQ(path.frames[0].period, 0.0f);
    }
}

}  // namespace
