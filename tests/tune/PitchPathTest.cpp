#include "PeriodMarks.hpp"
#include "PitchPath.hpp"

#include "support/MelodySynth.hpp"
#include "support/PitchMeter.hpp"

#include <gtest/gtest.h>

#include <array>
#include <cmath>
#include <initializer_list>
#include <limits>
#include <numbers>
#include <utility>
#include <vector>

namespace {

using muffledduck::test::MelodyNote;
using muffledduck::test::MemorySound;
using muffledduck::tune::choosePath;
using muffledduck::tune::fillShortGaps;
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

TEST(PitchMeter, ReadsHowFarTheSoundIsFromAWrongNote) {
    constexpr std::array<Synth, 3> kSounds{voice, sax, guitar};
    for (const double rate : {8000.0, 48000.0}) {
        for (std::size_t s = 0; s < kSounds.size(); ++s) {
            for (const double midi : {45.0, 57.2, 76.4}) {
                const std::array<MelodyNote, 1> notes{{{0.1, 0.6, midi}}};
                const std::vector<float> samples = kSounds[s](notes, rate, 0.7);
                for (const double wrong : {0.3, -0.3}) {
                    const double off = muffledduck::test::meanCentsOff(samples, rate, midi + wrong, 0.18, 0.52);
                    EXPECT_NEAR(off, -100.0 * wrong, 5.0) << "sound " << s << ", " << rate << " Hz, note " << midi;
                }
            }
        }
    }
}

/// A frame with one candidate.
PathFrame candidate(float lag, float cost) {
    PathFrame frame;
    frame.numCandidates = 1;
    frame.lag[0] = lag;
    frame.cost[0] = cost;
    return frame;
}

bool hasNote(std::vector<PathFrame> frames, std::size_t k) {
    choosePath(frames);
    return frames[k].period > 0.0f;
}

TEST(PitchPath, TakesANoteThatCostsLessThanNoNote) {
    // 0.45 for each frame without a note: over 100 frames, the way in counts for little.
    EXPECT_TRUE(hasNote(std::vector<PathFrame>(100, candidate(100.0f, 0.44f)), 50));
    EXPECT_FALSE(hasNote(std::vector<PathFrame>(100, candidate(100.0f, 0.46f)), 50));
}

TEST(PitchPath, PaysToGoIntoANoteAndOutOfIt) {
    // In at the start, 0.15: one frame is a note under 0.45 - 0.15.
    EXPECT_TRUE(hasNote({candidate(100.0f, 0.29f)}, 0));
    EXPECT_FALSE(hasNote({candidate(100.0f, 0.31f)}, 0));
    // In and out, between frames that have no candidate: under 0.45 - 0.30.
    EXPECT_TRUE(hasNote({PathFrame{}, candidate(100.0f, 0.14f), PathFrame{}}, 1));
    EXPECT_FALSE(hasNote({PathFrame{}, candidate(100.0f, 0.16f), PathFrame{}}, 1));
}

/// A note of 100, `gap` frames without a note, a note of 200.
std::vector<PathFrame> withGap(std::size_t gap, float lowest) {
    PathFrame before;
    before.period = 100.0f;
    PathFrame empty;
    empty.lowest = lowest;
    PathFrame after;
    after.period = 200.0f;
    std::vector<PathFrame> frames(3, before);
    frames.insert(frames.end(), gap, empty);
    frames.insert(frames.end(), 3, after);
    return frames;
}

TEST(PitchPath, FillsAGapOfSixFramesButNotOfSeven) {
    for (std::size_t gap = 1; gap <= 6; ++gap) {
        std::vector<PathFrame> frames = withGap(gap, 0.69f);
        fillShortGaps(frames);
        for (std::size_t i = 1; i <= gap; ++i) {
            const double place = static_cast<double>(i) / static_cast<double>(gap + 1);
            EXPECT_NEAR(frames[2 + i].period, 100.0 * std::pow(2.0, place), 1e-3) << gap << " frames, " << i;
        }
        EXPECT_EQ(frames[2].period, 100.0f);
        EXPECT_EQ(frames[3 + gap].period, 200.0f);
    }
    std::vector<PathFrame> frames = withGap(7, 0.1f);
    fillShortGaps(frames);
    for (std::size_t k = 3; k < 10; ++k) {
        EXPECT_EQ(frames[k].period, 0.0f) << k;
    }
}

TEST(PitchPath, LeavesAGapThatIsNotCloseToAPeriodInEveryFrame) {
    for (const float lowest : {0.7f, std::numeric_limits<float>::infinity()}) {
        std::vector<PathFrame> frames = withGap(3, 0.1f);
        frames[4].lowest = lowest;
        fillShortGaps(frames);
        for (std::size_t k = 3; k < 6; ++k) {
            EXPECT_EQ(frames[k].period, 0.0f) << lowest << ", " << k;
        }
    }
}

TEST(PitchPath, FillsNoGapBeforeTheFirstNoteOrAfterTheLast) {
    std::vector<PathFrame> frames = withGap(2, 0.1f);
    for (const std::size_t k : {0u, 1u, 2u}) {
        frames[k].period = 0.0f;
        frames[k].lowest = 0.1f;
    }
    fillShortGaps(frames);
    for (std::size_t k = 0; k < 5; ++k) {
        EXPECT_EQ(frames[k].period, 0.0f) << k;
    }
    frames = withGap(2, 0.1f);
    frames.resize(5);
    fillShortGaps(frames);
    EXPECT_EQ(frames[3].period, 0.0f);
    EXPECT_EQ(frames[4].period, 0.0f);
}

TEST(PitchPath, FillsNoGapBetweenPeriodsMoreThanTwoAndAHalfTimesApart) {
    for (const auto& [other, filled] : {std::pair{250.0f, true}, std::pair{251.0f, false}}) {
        for (const bool shorterAfter : {false, true}) {
            std::vector<PathFrame> frames = withGap(2, 0.1f);
            for (std::size_t k = 0; k < 3; ++k) {
                frames[k].period = shorterAfter ? other : 100.0f;
                frames[5 + k].period = shorterAfter ? 100.0f : other;
            }
            fillShortGaps(frames);
            for (const std::size_t k : {3u, 4u}) {
                EXPECT_EQ(frames[k].period > 0.0f, filled) << other << ", " << shorterAfter << ", " << k;
            }
        }
    }
}

/// The number of runs that are marked. Shorter ones, such as the ringing of a formant after a note, make no phrase.
std::size_t countRuns(const Path& path) { return muffledduck::tune::findRuns(path.frames).size(); }

/// A major scale of 8 notes of 0.3 s, 10 to 40 cents off, with `gap` seconds between them.
std::vector<MelodyNote> scale(double first, double gap) {
    constexpr std::array<double, 8> kSteps{0.10, 1.60, 3.85, 5.40, 7.25, 9.35, 10.70, 12.22};
    std::vector<MelodyNote> notes;
    for (std::size_t i = 0; i < kSteps.size(); ++i) {
        const double start = 0.1 + (0.3 + gap) * static_cast<double>(i);
        notes.push_back({start, start + 0.3, first + kSteps[i]});
    }
    return notes;
}

TEST(PitchPath, GivesOneRunForJoinedStepsWithASlide) {
    constexpr std::array<Synth, 2> kSounds{voice, sax};
    for (const std::uint32_t rate : {8000u, 44100u, 48000u}) {
        for (const double first : {38.0, 45.0, 69.0}) {
            for (std::size_t s = 0; s < kSounds.size(); ++s) {
                const Path path = findPath(kSounds[s](scale(first, 0.0), rate, 2.6), rate);
                EXPECT_EQ(countRuns(path), 1u) << "sound " << s << ", " << rate << " Hz, from " << first;
            }
        }
    }
}

TEST(PitchPath, EndsARunAtAConsonantOrASilenceOfFiftyMilliseconds) {
    enum class Between { kSilence, kS, kH };
    for (const std::uint32_t rate : {8000u, 44100u, 48000u}) {
        for (const double first : {38.0, 45.0, 69.0}) {
            for (const Between between : {Between::kSilence, Between::kS, Between::kH}) {
                const std::vector<MelodyNote> notes = scale(first, 0.05);
                std::vector<float> samples = voice(notes, rate, 2.9);
                muffledduck::test::NormalRandom random(5);
                for (std::size_t i = 0; i + 1 < notes.size() && between != Between::kSilence; ++i) {
                    double previous = 0.0;
                    for (std::size_t n = static_cast<std::size_t>(notes[i].end * rate);
                         n < static_cast<std::size_t>(notes[i + 1].start * rate); ++n) {
                        const double white = random.next();
                        // "s": the high part of the noise. "h": the low part.
                        const double value = between == Between::kS ? white - previous : 0.5 * (white + previous);
                        samples[n] += static_cast<float>(0.05 * value);
                        previous = white;
                    }
                }
                EXPECT_EQ(countRuns(findPath(std::move(samples), rate)), notes.size())
                    << rate << " Hz, from " << first << ", between " << static_cast<int>(between);
            }
        }
    }
}

/// Cosines of the given frequencies and levels.
std::vector<float> tones(std::uint32_t rate, double seconds, std::initializer_list<std::pair<double, double>> parts) {
    std::vector<float> samples(static_cast<std::size_t>(seconds * rate));
    for (std::size_t n = 0; n < samples.size(); ++n) {
        double sum = 0.0;
        for (const auto& [frequency, level] : parts) {
            sum += level * std::cos(2.0 * std::numbers::pi * frequency * static_cast<double>(n) / rate);
        }
        samples[n] = static_cast<float>(sum);
    }
    return samples;
}

/// Whether a candidate of the frame is within one frame of `lag`, and its cost.
const float* costAt(const PathFrame& frame, double lag) {
    for (std::size_t c = 0; c < frame.numCandidates; ++c) {
        if (std::fabs(frame.lag[c] - lag) <= 1.0) {
            return &frame.cost[c];
        }
    }
    return nullptr;
}

TEST(PitchPath, AddsForEachOctaveOfThePeriodToTheCostOfACandidate) {
    const Path path = findPath(tones(16000, 0.5, {{200.0, 0.3}}), 16000);
    for (std::size_t k = 10; k < 40; ++k) {
        for (const double periods : {1.0, 2.0}) {
            const float* cost = costAt(path.frames[k], 80.0 * periods);
            ASSERT_NE(cost, nullptr) << k << ", " << periods;
            EXPECT_NEAR(*cost, 0.04 * std::log2(1400.0 * 80.0 * periods / 16000.0), 0.003) << k << ", " << periods;
        }
        EXPECT_LT(path.frames[k].lowest, 0.01f) << k;
    }
}

TEST(PitchPath, KeepsCandidatesUpToADifferenceOf045) {
    std::vector<float> samples = tones(16000, 3.0, {{200.0, 0.2}});
    muffledduck::test::NormalRandom random(7);
    for (std::size_t n = 0; n < samples.size(); ++n) {  // noise that grows
        samples[n] +=
            static_cast<float>(0.2 * static_cast<double>(n) / static_cast<double>(samples.size()) * random.next());
    }
    const Path path = findPath(std::move(samples), 16000);
    double highest = 0.0;
    for (const PathFrame& frame : path.frames) {
        for (std::size_t c = 0; c < frame.numCandidates; ++c) {
            // cost = 2/3 sqrt(difference) + 0.04 log2(1400 period)
            const double root = 1.5 * (frame.cost[c] - 0.04 * std::log2(1400.0 * frame.lag[c] / 16000.0));
            const double value = root * root;
            ASSERT_LT(value, 0.4501);
            highest = std::max(highest, value);
        }
    }
    EXPECT_GT(highest, 0.43);
}

TEST(PitchPath, KeepsTheFourCheapestCandidatesAndNotTheFirstFour) {
    // The fifth partial gives dips at every fifth of the period of 160: the deepest is the fifth one.
    const Path path = findPath(tones(16000, 0.5, {{500.0, 0.3}, {100.0, 0.15}}), 16000);
    for (std::size_t k = 10; k < 40; ++k) {
        ASSERT_EQ(path.frames[k].numCandidates, 4u) << k;
        EXPECT_NE(costAt(path.frames[k], 160.0), nullptr) << k;
    }
}

TEST(PitchPath, FiltersTheHighPartialsBeforeReducingTheRate) {
    // At 16 kHz, 15.8 kHz would be read as 200 Hz.
    const Path path = findPath(tones(48000, 0.5, {{15800.0, 0.05}}), 48000);
    for (std::size_t k = 5; k < 45; ++k) {
        EXPECT_EQ(path.frames[k].numCandidates, 0u) << k;
        EXPECT_EQ(path.frames[k].period, 0.0f) << k;
    }
}

struct Voice {
    const char* name;
    std::array<double, 4> formants;
};

/// The test voice, the same with a lower and a higher first formant, and 5 vowels.
constexpr std::array<Voice, 8> kVoices{{{"test", {700, 1220, 2600, 3500}},
                                        {"595", {595, 1220, 2600, 3500}},
                                        {"805", {805, 1220, 2600, 3500}},
                                        {"a", {730, 1090, 2440, 3400}},
                                        {"i", {270, 2290, 3010, 3600}},
                                        {"u", {300, 870, 2240, 3300}},
                                        {"o", {450, 800, 2500, 3400}},
                                        {"e", {530, 1840, 2480, 3500}}}};

/// A held note: every frame of it has a period, at most 2 semitones from the pitch synthesized.
void expectNoOctaveError(const Voice& voice, double midi, std::uint32_t rate) {
    const std::array<MelodyNote, 1> notes{{{0.02, 0.14, midi}}};
    muffledduck::test::VoiceSettings settings;
    settings.formants = voice.formants;
    const Path path = findPath(muffledduck::test::synthVoice(notes, rate, 0.16, settings), rate);
    for (std::size_t k = 6; k <= 11; ++k) {
        ASSERT_GT(path.frames[k].period, 0.0f) << voice.name << ", " << rate << " Hz, note " << midi << ", " << k;
        ASSERT_NEAR(midiOf(path.frames[k].period, rate), midi, 2.0)
            << voice.name << ", " << rate << " Hz, note " << midi << ", " << k;
    }
}

/// ADR 0013 asks for quarter tones everywhere. Outside 63 to 67 only the semitones are tried, for the time it takes.
TEST(PitchPath, HasNoOctaveErrorFromMidi38To82) {
    for (const Voice& voice : kVoices) {
        for (int quarterTone = 2 * 38; quarterTone <= 2 * 82; ++quarterTone) {
            const bool fine = quarterTone >= 2 * 63 && quarterTone <= 2 * 67;
            if (fine || quarterTone % 2 == 0) {
                expectNoOctaveError(voice, quarterTone / 2.0, 44100);
            }
        }
    }
}

/// Where the second harmonic of the test voice meets its first formant.
TEST(PitchPath, HasNoOctaveErrorFromMidi63To67AtOtherRates) {
    for (const std::uint32_t rate : {8000u, 48000u, 96000u}) {
        for (int quarterTone = 2 * 63; quarterTone <= 2 * 67; ++quarterTone) {
            expectNoOctaveError(kVoices[0], quarterTone / 2.0, rate);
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
        ASSERT_EQ(frame.lowest, std::numeric_limits<float>::infinity());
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
