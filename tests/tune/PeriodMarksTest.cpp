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
    EXPECT_LT(found.marks[found.phrases[0].endMark - 1], 0.63 * 44100);  // the decaying end of the first note
    EXPECT_GT(found.marks[found.phrases[1].firstMark], 0.65 * 44100);
}

/// The ringing of a formant after a note has a period up to 10 times shorter: it must not be joined to the note.
TEST(PeriodMarks, KeepThePeriodOfTheNoteAtItsEnd) {
    constexpr std::uint32_t kRate = 48000;
    for (const double silence : {0.080, 0.150}) {
        for (int key = 38; key <= 82; key += 4) {
            std::vector<MelodyNote> notes;
            for (int i = 0; i < 5 && key + i <= 82; ++i) {
                const double start = 0.1 + (0.4 + silence) * i;
                notes.push_back({start, start + 0.4, static_cast<double>(key + i)});
            }
            const PeriodMarks found = findMarks(muffledduck::test::synthVoice(notes, kRate, 3.0), kRate);
            expectWellFormed(found);
            ASSERT_EQ(found.phrases.size(), notes.size()) << key << ", " << silence;
            for (std::size_t i = 0; i < notes.size(); ++i) {
                const double period = kRate / muffledduck::test::midiToHz(notes[i].midi);
                const std::uint32_t end = found.phrases[i].endMark;
                ASSERT_GT(end - found.phrases[i].firstMark, 5u);
                for (std::uint32_t mark = end - 5; mark < end; ++mark) {
                    const double distance = found.marks[mark] - found.marks[mark - 1];
                    EXPECT_LE(std::max(distance / period, period / distance), 1.4)
                        << "note " << notes[i].midi << ", " << silence << " s of silence, mark " << end - mark;
                }
            }
        }
    }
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
                    // An attack would make one phrase more than there are runs. A wide slide may end a run.
                    EXPECT_EQ(found.phrases.size(), runs)
                        << (isVoice ? "voice, " : "sax, ") << rate << " Hz, from " << first << ", step " << step;
                    if (step <= 2.0) {
                        EXPECT_EQ(runs, 1u)
                            << (isVoice ? "voice, " : "sax, ") << rate << " Hz, from " << first << ", step " << step;
                    }
                }
            }
        }
    }
}

constexpr double kPeriod = 480.0;  // 100 Hz at 48 kHz
constexpr std::size_t kStep = 30;  // the mark around which the step is made

/// A steady tone to which a tone of 6 kHz is added. It multiplies the energy of the differences by `rise` over a
/// whole period, and starts `inside` of a period before the end of the period of mark kStep.
PeriodMarks findMarksOfAStep(double rise, double inside) {
    constexpr double kRate = 48000.0;
    const auto power = [](double frequency, double level) {
        return std::pow(level * 2.0 * std::sin(std::numbers::pi * frequency / kRate), 2.0) / 2.0;
    };
    double base = 0.0;
    for (int k = 1; k <= 3; ++k) {
        base += power(100.0 * k, 0.2 / k);
    }
    const double high = std::sqrt((rise - 1.0) * base / power(6000.0, 1.0));
    const std::size_t start = static_cast<std::size_t>((static_cast<double>(kStep) + 0.5 - inside) * kPeriod);
    std::vector<float> samples(28800);
    for (std::size_t n = 0; n < samples.size(); ++n) {
        double sum = 0.0;
        for (int k = 1; k <= 3; ++k) {
            sum += 0.2 / k * std::cos(2.0 * std::numbers::pi * k * static_cast<double>(n) / kPeriod);
        }
        if (n >= start) {
            sum += high * std::sin(2.0 * std::numbers::pi * 6000.0 * static_cast<double>(n - start) / kRate);
        }
        samples[n] = static_cast<float>(sum);
    }
    return findMarks(std::move(samples), 48000);
}

/// The attack removed the mark at `mark` periods: the phrases are two periods apart around it.
void expectAttackAt(const PeriodMarks& found, std::size_t mark) {
    expectWellFormed(found);
    ASSERT_EQ(found.phrases.size(), 2u);
    const double last = found.marks[found.phrases[0].endMark - 1];
    const double next = found.marks[found.phrases[1].firstMark];
    EXPECT_NEAR(last, (static_cast<double>(mark) - 1.0) * kPeriod, 5.0);
    EXPECT_NEAR(next, (static_cast<double>(mark) + 1.0) * kPeriod, 5.0);
}

TEST(PeriodMarks, RemovesTheMarkOfAnAttack) { expectAttackAt(findMarksOfAStep(10.0, 0.0), kStep + 1); }

TEST(PeriodMarks, MovesAnAttackBackWhenThePeriodBeforeHasAlreadyRisen) {
    expectAttackAt(findMarksOfAStep(10.0, 0.2), kStep);       // 2.8 times in the period before
    expectAttackAt(findMarksOfAStep(10.0, 0.09), kStep);      // 1.8 times
    expectAttackAt(findMarksOfAStep(10.0, 0.03), kStep + 1);  // 1.3 times
}

TEST(PeriodMarks, TakesARiseOfMoreThanFourTimesForAnAttack) {
    EXPECT_EQ(findMarksOfAStep(3.6, 0.0).phrases.size(), 1u);
    expectAttackAt(findMarksOfAStep(4.4, 0.0), kStep + 1);
}

TEST(PeriodMarks, ReadsEachPitchFromTheMarksTenMillisecondsAway) {
    constexpr double kRate = 48000.0;
    const std::array<MelodyNote, 1> notes{{{0.1, 0.9, 67.0}}};
    muffledduck::test::VoiceSettings settings;
    settings.jitter = 0.03;  // periods of unequal lengths: another reach gives another pitch
    const PeriodMarks found = findMarks(muffledduck::test::synthVoice(notes, kRate, 1.0, settings), 48000);
    expectWellFormed(found);
    ASSERT_EQ(found.phrases.size(), 1u);
    for (std::size_t i = 0; i < found.marks.size(); ++i) {
        std::size_t low = i;
        while (low > 0 && found.marks[i] - found.marks[low] < 0.010 * kRate) {
            --low;
        }
        std::size_t high = i;
        while (high + 1 < found.marks.size() && found.marks[high] - found.marks[i] < 0.010 * kRate) {
            ++high;
        }
        const double period = (found.marks[high] - found.marks[low]) / static_cast<double>(high - low);
        ASSERT_NEAR(found.pitches[i], 69.0 + 12.0 * std::log2(kRate / period / 440.0), 1e-4) << i;
    }
}

TEST(PeriodMarks, KeepsThePeriodOfAToneThatFadesOrGrows) {
    for (const double perSecond : {-20.0, 20.0}) {
        std::vector<float> samples(14400);
        for (std::size_t n = 0; n < samples.size(); ++n) {
            const double seconds = static_cast<double>(n) / 48000.0;
            const double envelope = std::exp(perSecond * (perSecond < 0.0 ? seconds : seconds - 0.3));
            samples[n] = static_cast<float>(0.5 * envelope *
                                            std::cos(2.0 * std::numbers::pi * static_cast<double>(n) / kPeriod));
        }
        const PeriodMarks found = findMarks(std::move(samples), 48000);
        ASSERT_GT(found.marks.size(), 20u) << perSecond;
        for (std::size_t i = 2; i + 2 < found.marks.size(); ++i) {
            ASSERT_NEAR(found.marks[i] - found.marks[i - 1], kPeriod, 0.001 * kPeriod) << perSecond << ", " << i;
        }
    }
}

/// The marks of the frames [run.first, run.end) of a tone that has a peak at `peak` and every `period` around it.
/// At 22050 Hz a frame is 221 samples: half a frame is not a whole number.
PeriodMarks marksOfARun(FrameRun run, double peak, double period) {
    std::vector<float> samples(8000);
    for (std::size_t n = 0; n < samples.size(); ++n) {
        double sum = 0.0;
        for (int k = 1; k <= 3; ++k) {
            sum += std::cos(2.0 * std::numbers::pi * k * (static_cast<double>(n) - peak) / period) / k;
        }
        samples[n] = static_cast<float>(0.2 * sum);
    }
    MemorySound sound(std::move(samples));
    PathFrame frame;
    frame.period = static_cast<float>(period);
    const std::vector<PathFrame> frames(40, frame);
    PeriodMarks result;
    muffledduck::tune::appendRunMarks(sound, 22050, 221, frames, run, result);
    return result;
}

TEST(PeriodMarks, StopAtHalfAFrameAfterTheLastFrameOfTheRun) {
    const double end = 20 * 221 - 110.5;
    const PeriodMarks found = marksOfARun({1, 20}, 231.0, (end + 0.25 - 231.0) / 41.0);
    ASSERT_FALSE(found.marks.empty());
    EXPECT_LT(found.marks.back(), end);
    EXPECT_GT(found.marks.back(), end - 101.0);
}

TEST(PeriodMarks, StartAtHalfAFrameBeforeTheFirstFrameOfTheRun) {
    const double from = 20 * 221 - 110.5;
    const PeriodMarks found = marksOfARun({20, 30}, 4409.0, 4409.0 - (from + 0.25));
    ASSERT_FALSE(found.marks.empty());
    EXPECT_NEAR(found.marks.front(), from + 0.25, 0.1);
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
