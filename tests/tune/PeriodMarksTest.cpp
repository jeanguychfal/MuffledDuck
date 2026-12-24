#include "PeriodMarks.hpp"

#include "support/MelodySynth.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <numbers>
#include <vector>

namespace {

using muffledduck::test::MelodyNote;
using muffledduck::test::MemorySound;
using muffledduck::tune::FrameRun;
using muffledduck::tune::PathFrame;
using muffledduck::tune::PeriodMarks;
using muffledduck::tune::Phrase;
using muffledduck::tune::PitchPath;

/// The marks of all the runs; `runs` receives their number, which is that of the phrases when there is no attack.
PeriodMarks findMarks(std::vector<float> samples, std::uint32_t sampleRate, std::size_t* runs = nullptr) {
    MemorySound sound(std::move(samples));
    PitchPath path(sound, sampleRate);
    while (!path.readFrames()) {
    }
    path.findPath();
    PeriodMarks result;
    for (const FrameRun& run : muffledduck::tune::findRuns(path.frames())) {
        muffledduck::tune::appendRunMarks(sound, sampleRate, path.hop(), path.frames(), run, result);
        if (runs != nullptr) {
            ++*runs;
        }
    }
    return result;
}

/// Every mark is in exactly one phrase, in order, and increases.
void expectWellFormed(const PeriodMarks& found) {
    ASSERT_EQ(found.pitches.size(), found.marks.size());
    std::uint32_t next = 0;
    for (const Phrase& phrase : found.phrases) {
        ASSERT_EQ(phrase.firstMark, next);
        ASSERT_GE(phrase.endMark, phrase.firstMark + 2);
        next = phrase.endMark;
    }
    ASSERT_EQ(next, found.marks.size());
    for (std::size_t i = 1; i < found.marks.size(); ++i) {
        ASSERT_GT(found.marks[i], found.marks[i - 1]);
    }
}

std::vector<PathFrame> pathWithRuns(std::initializer_list<std::pair<std::size_t, float>> parts) {
    std::vector<PathFrame> frames;
    for (const auto& [count, period] : parts) {
        PathFrame frame;
        frame.period = period;
        frames.insert(frames.end(), count, frame);
    }
    return frames;
}

TEST(PeriodMarks, RunsLastFiftyMillisecondsAtLeastAndTenSecondsAtMost) {
    const std::vector<PathFrame> frames =
        pathWithRuns({{4, 100.0f}, {1, 0.0f}, {5, 100.0f}, {2, 0.0f}, {2003, 100.0f}});
    const std::vector<FrameRun> runs = muffledduck::tune::findRuns(frames);
    ASSERT_EQ(runs.size(), 3u);  // the 3 frames left after 20 s are too short
    EXPECT_EQ(runs[0].first, 5u);
    EXPECT_EQ(runs[0].end, 10u);
    EXPECT_EQ(runs[1].first, 12u);
    EXPECT_EQ(runs[1].end, 1012u);
    EXPECT_EQ(runs[2].first, 1012u);
    EXPECT_EQ(runs[2].end, 2012u);
}

/// One second of partials in phase: one peak in each period, at k * sampleRate / frequency.
std::vector<float> steadyTone(std::uint32_t sampleRate, double frequency) {
    std::vector<float> samples(sampleRate);
    for (std::size_t n = 0; n < samples.size(); ++n) {
        double sum = 0.0;
        for (int k = 1; k <= 5; ++k) {
            sum += std::cos(2.0 * std::numbers::pi * k * frequency * static_cast<double>(n) / sampleRate) / k;
        }
        samples[n] = static_cast<float>(0.2 * sum);
    }
    return samples;
}

TEST(PeriodMarks, AreWithinHalfAPercentOfAPeriodOfTheKnownOnesOnASteadyTone) {
    for (const std::uint32_t rate : {44100u, 48000u, 96000u}) {
        for (const double frequency : {82.4, 196.3, 440.7}) {
            const PeriodMarks found = findMarks(steadyTone(rate, frequency), rate);
            expectWellFormed(found);
            ASSERT_EQ(found.phrases.size(), 1u) << rate << " Hz, " << frequency;
            ASSERT_GT(found.marks.size(), static_cast<std::size_t>(0.9 * frequency));
            const double period = rate / frequency;
            double worst = 0.0;
            for (const double mark : found.marks) {
                worst = std::max(worst, std::fabs(mark / period - std::round(mark / period)));
            }
            EXPECT_LE(worst, 0.005) << rate << " Hz, " << frequency;
            const double midi = 69.0 + 12.0 * std::log2(frequency / 440.0);
            for (const float pitch : found.pitches) {
                ASSERT_NEAR(pitch, midi, 0.02) << rate << " Hz, " << frequency;
            }
        }
    }
}

/// Where the periods are short in frames, the small error of each step adds up: each mark is then checked against
/// the one before.
TEST(PeriodMarks, AreOnePeriodApartWithinHalfAPercentOnAHighSteadyTone) {
    for (const std::uint32_t rate : {16000u, 44100u, 48000u, 96000u}) {
        const double frequency = 987.6;
        const PeriodMarks found = findMarks(steadyTone(rate, frequency), rate);
        expectWellFormed(found);
        ASSERT_GT(found.marks.size(), static_cast<std::size_t>(0.9 * frequency));
        const double period = rate / frequency;
        for (std::size_t i = 1; i < found.marks.size(); ++i) {
            ASSERT_NEAR(found.marks[i] - found.marks[i - 1], period, 0.005 * period) << rate << " Hz, mark " << i;
        }
    }
}

TEST(PeriodMarks, MarksEveryPeriodOfAHeldNote) {
    const std::array<MelodyNote, 1> notes{{{0.2, 1.2, 57.0}}};  // 220 Hz
    const PeriodMarks found = findMarks(muffledduck::test::synthSax(notes, 48000.0, 1.4), 48000);
    expectWellFormed(found);
    ASSERT_EQ(found.phrases.size(), 1u);
    EXPECT_NEAR(found.marks.front(), 0.2 * 48000, 0.03 * 48000);
    EXPECT_NEAR(found.marks.back(), 1.2 * 48000, 0.03 * 48000);
    for (std::size_t i = 1; i < found.marks.size(); ++i) {
        if (found.marks[i - 1] > 0.25 * 48000 && found.marks[i] < 1.15 * 48000) {  // away from the fades
            ASSERT_NEAR(found.marks[i] - found.marks[i - 1], 48000.0 / 220.0, 1.0) << i;
        }
    }
}

TEST(PeriodMarks, PutsAPhraseOnEachSideOfAGap) {
    const std::array<MelodyNote, 2> notes{{{0.1, 0.6, 50.0}, {0.68, 1.2, 52.0}}};
    const PeriodMarks found = findMarks(muffledduck::test::synthVoice(notes, 44100.0, 1.4), 44100);
    expectWellFormed(found);
    ASSERT_EQ(found.phrases.size(), 2u);
    EXPECT_LT(found.marks[found.phrases[0].endMark - 1], 0.63 * 44100);
    EXPECT_GT(found.marks[found.phrases[1].firstMark], 0.65 * 44100);
}

TEST(PeriodMarks, FindsNoMarkInSilenceOrWhiteNoise) {
    EXPECT_TRUE(findMarks(std::vector<float>(96000, 0.0f), 48000).marks.empty());
    for (const std::uint32_t rate : {8000u, 44100u, 48000u}) {
        for (const double level : {0.002, 0.05, 0.3}) {
            std::vector<float> noise(3 * rate);
            muffledduck::test::addNoise(noise, level, 17);
            const PeriodMarks found = findMarks(std::move(noise), rate);
            EXPECT_TRUE(found.marks.empty()) << rate << " Hz, level " << level;
            EXPECT_TRUE(found.phrases.empty());
        }
    }
}

TEST(PeriodMarks, StartsAPhraseAtEachOfEightyPlucks) {
    constexpr std::uint32_t kRate = 48000;
    constexpr std::array<int, 4> kSteps{0, 1, 2, 5};
    int plucks = 0;
    for (int melody = 0; melody < 10; ++melody) {
        // Nine joined notes from D2 to E5: eight plucks on a sounding string.
        std::vector<MelodyNote> notes;
        int key = 38 + melody * 3;
        for (int i = 0; i < 9; ++i) {
            const double start = 0.1 + 0.45 * i;
            notes.push_back({start, start + 0.45, static_cast<double>(key)});
            const int step = kSteps[static_cast<std::size_t>((melody + i) % 4)];
            key = std::min(76, key + (i % 3 == 2 ? -step : step));
        }
        const PeriodMarks found = findMarks(muffledduck::test::synthGuitar(notes, kRate, 4.3), kRate);
        expectWellFormed(found);
        EXPECT_EQ(found.phrases.size(), notes.size()) << melody;
        for (std::size_t i = 1; i < notes.size(); ++i) {
            const double pluck = notes[i].start * kRate;
            const bool starts = std::any_of(found.phrases.begin(), found.phrases.end(), [&](const Phrase& phrase) {
                const double first = found.marks[phrase.firstMark];
                // The mark at the attack is removed: the phrase starts at most about two periods after the pluck.
                return first > pluck - 0.005 * kRate && first < pluck + 0.035 * kRate;
            });
            EXPECT_TRUE(starts) << "melody " << melody << ", pluck " << i;
            ++plucks;
        }
    }
    EXPECT_EQ(plucks, 80);
}

/// Eight joined notes, each `step` semitones from the one before, up then down.
std::vector<MelodyNote> joinedNotes(double first, double step) {
    std::vector<MelodyNote> notes;
    double midi = first + 0.2;
    for (int i = 0; i < 8; ++i) {
        const double start = 0.1 + 0.4 * i;
        notes.push_back({start, start + 0.4, midi});
        midi += i < 4 ? step : -step;
    }
    return notes;
}

TEST(PeriodMarks, FindsNoAttackForVoiceAndSax) {
    for (const std::uint32_t rate : {8000u, 48000u}) {
        for (const double first : {45.0, 64.0, 72.0}) {
            for (const double step : {0.0, 1.0, 2.0, 5.0}) {
                const std::vector<MelodyNote> notes = joinedNotes(first, step);
                for (const bool isVoice : {true, false}) {
                    std::vector<float> samples = isVoice ? muffledduck::test::synthVoice(notes, rate, 3.4)
                                                         : muffledduck::test::synthSax(notes, rate, 3.4);
                    std::size_t runs = 0;
                    const PeriodMarks found = findMarks(std::move(samples), rate, &runs);
                    expectWellFormed(found);
                    // An attack would make one phrase more than there are runs. A slide may end a run.
                    EXPECT_EQ(found.phrases.size(), runs)
                        << (isVoice ? "voice, " : "sax, ") << rate << " Hz, from " << first << ", step " << step;
                }
            }
        }
    }
}

TEST(PeriodMarks, MarksANoteLongerThanARunWithoutOverlap) {
    const std::array<MelodyNote, 1> notes{{{0.1, 10.6, 45.0}}};
    const PeriodMarks found = findMarks(muffledduck::test::synthSax(notes, 8000.0, 10.7), 8000);
    expectWellFormed(found);
    ASSERT_EQ(found.phrases.size(), 2u);
    const std::size_t cut = found.phrases[1].firstMark;
    EXPECT_NEAR(found.marks[cut] - found.marks[cut - 1], 8000.0 / 110.0, 0.5 * 8000.0 / 110.0);
}

}  // namespace
