#include "muffledduck/tune/PitchAnalysis.hpp"

#include "support/MelodySynth.hpp"
#include "support/PitchMeter.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <numbers>
#include <stdexcept>
#include <vector>

namespace {

using muffledduck::test::MelodyNote;
using muffledduck::test::MemorySound;
using muffledduck::test::NormalRandom;
using muffledduck::tune::Note;
using muffledduck::tune::PitchAnalysis;
using muffledduck::tune::PitchMap;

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

constexpr std::array<Synth, 3> kSounds{voice, sax, guitar};
constexpr std::size_t kGuitar = 2;

/// The map of a sound, with what every map must be.
PitchMap analyze(std::vector<float> samples, std::uint32_t sampleRate) {
    MemorySound sound(std::move(samples));
    PitchAnalysis analysis(sound, sampleRate);
    while (!analysis.step()) {
    }
    const PitchMap& map = analysis.map();
    EXPECT_EQ(map.sampleRate, sampleRate);
    EXPECT_EQ(map.numFrames, sound.numFrames());
    EXPECT_EQ(map.pitches.size(), map.marks.size());
    EXPECT_TRUE(std::adjacent_find(map.marks.begin(), map.marks.end(), std::greater_equal<>{}) == map.marks.end());
    std::uint32_t next = 0;
    double clear = 0.0;
    for (const Note& note : map.notes) {
        EXPECT_EQ(note.firstMark, next);
        EXPECT_GT(note.endMark, note.firstMark);
        next = note.endMark;
        if (note.endMark <= map.marks.size() && note.endMark > note.firstMark) {
            clear += (map.marks[note.endMark - 1] - map.marks[note.firstMark]) / sampleRate;
        }
    }
    EXPECT_EQ(next, map.marks.size());
    EXPECT_NEAR(map.clearSeconds, clear, 1e-9);
    return map;
}

/// A major scale of 8 notes, 10 to 40 cents off, with `gap` seconds between them.
std::vector<MelodyNote> scale(double first, double gap, double length = 0.3) {
    constexpr std::array<double, 8> kSteps{0.10, 1.60, 3.85, 5.40, 7.25, 9.35, 10.70, 12.22};
    std::vector<MelodyNote> notes;
    for (std::size_t i = 0; i < kSteps.size(); ++i) {
        const double start = 0.1 + (length + gap) * static_cast<double>(i);
        notes.push_back({start, start + length, first + kSteps[i]});
    }
    return notes;
}

void expectNotes(const PitchMap& map, std::span<const MelodyNote> played, double cents) {
    ASSERT_EQ(map.notes.size(), played.size());
    for (std::size_t i = 0; i < played.size(); ++i) {
        EXPECT_NEAR(100.0 * map.notes[i].midi, 100.0 * played[i].midi, cents) << "note " << i;
    }
}

/// Each note of the map against the pitch that PitchMeter reads in the held part of it: what is heard differs from
/// the pitch synthesized by the jitter of the voice and the stiffness of the string.
void expectPitchesHeard(const PitchMap& map, std::span<const float> samples, std::uint32_t rate,
                        std::span<const MelodyNote> played) {
    ASSERT_EQ(map.notes.size(), played.size());
    for (std::size_t i = 0; i < played.size(); ++i) {
        const double off = muffledduck::test::meanCentsOff(samples, rate, played[i].midi, played[i].start + 0.06,
                                                           played[i].end - 0.06);
        EXPECT_NEAR(100.0 * (map.notes[i].midi - played[i].midi), off, 3.0) << "note " << i;
    }
}

/// The scales of AC3 from `first`, with notes of `length` seconds, joined or not.
void expectScales(std::uint32_t rate, double first, double length) {
    for (const double gap : {0.0, 0.080}) {
        for (std::size_t s = 0; s < kSounds.size(); ++s) {
            SCOPED_TRACE(testing::Message()
                         << "sound " << s << ", " << rate << " Hz, from " << first << ", gap " << gap);
            const std::vector<MelodyNote> notes = scale(first, gap, length);
            const std::vector<float> samples = kSounds[s](notes, rate, 0.2 + 8 * (length + gap));
            const PitchMap map = analyze(samples, rate);
            expectPitchesHeard(map, samples, rate, notes);
            // A joined scale of the voice or the sax is one phrase. A pluck and a gap start a new one.
            for (std::size_t i = 0; i < map.notes.size(); ++i) {
                EXPECT_EQ(map.notes[i].joined, i > 0 && gap == 0.0 && s != kGuitar) << "note " << i;
            }
        }
    }
}

/// The 66 cases of ADR 0013, and the high scale at 8 kHz, which holds with notes of this length.
TEST(PitchAnalysis, FindsTheEightNotesOfAScaleWithinThreeCents) {
    for (const std::uint32_t rate : {8000u, 44100u, 48000u, 96000u}) {
        for (const double first : {40.0, 55.0, 69.0}) {
            expectScales(rate, first, 0.5);
        }
    }
}

TEST(PitchAnalysis, FindsNotesOfThreeTenthsOfASecondWithinThreeCents) {
    for (const std::uint32_t rate : {44100u, 48000u}) {
        for (const double first : {40.0, 55.0, 69.0}) {
            expectScales(rate, first, 0.3);
        }
    }
}

/// Noise between the notes: the high part of white noise, as in an "s".
void addEss(std::vector<float>& samples, std::span<const MelodyNote> notes, double rate) {
    NormalRandom random(5);
    for (std::size_t i = 0; i + 1 < notes.size(); ++i) {
        double previous = 0.0;
        for (std::size_t n = static_cast<std::size_t>(notes[i].end * rate);
             n < static_cast<std::size_t>(notes[i + 1].start * rate); ++n) {
            const double white = random.next();
            samples[n] += static_cast<float>(0.05 * (white - previous));
            previous = white;
        }
    }
}

TEST(PitchAnalysis, KeepsNotesApartThatHaveAnEssOfFiftyMillisecondsBetweenThem) {
    for (const std::uint32_t rate : {8000u, 44100u, 48000u}) {
        for (const double first : {40.0, 55.0, 69.0}) {
            SCOPED_TRACE(testing::Message() << rate << " Hz, from " << first);
            const std::vector<MelodyNote> notes = scale(first, 0.050);
            std::vector<float> samples = voice(notes, rate, 3.0);
            addEss(samples, notes, rate);
            const PitchMap map = analyze(std::move(samples), rate);
            ASSERT_EQ(map.notes.size(), notes.size());
            for (const Note& note : map.notes) {
                EXPECT_FALSE(note.joined);
            }
        }
    }
}

TEST(PitchAnalysis, FindsTwentySyllablesAndMostOfThemClear) {
    std::vector<MelodyNote> notes;
    for (int i = 0; i < 20; ++i) {
        const double start = 0.1 + 0.25 * i;
        notes.push_back({start, start + 0.2, 57.0 + (i % 3)});
    }
    std::vector<float> samples = voice(notes, 44100.0, 5.2);
    addEss(samples, notes, 44100.0);
    const PitchMap map = analyze(std::move(samples), 44100);
    EXPECT_EQ(map.notes.size(), 20u);
    EXPECT_GT(map.clearSeconds, 0.6 * map.soundSeconds);
}

TEST(PitchAnalysis, FindsTheNotesUnderNoise) {
    const std::vector<MelodyNote> notes = scale(55.0, 0.0);
    for (std::size_t s = 0; s < kSounds.size(); ++s) {
        const std::vector<float> clean = kSounds[s](notes, 48000.0, 2.6);
        double sum = 0.0;
        for (const float sample : clean) {
            sum += static_cast<double>(sample) * sample;
        }
        const double rms = std::sqrt(sum / static_cast<double>(clean.size()));
        for (const double decibels : {-40.0, -30.0, -20.0}) {
            SCOPED_TRACE(testing::Message() << "sound " << s << ", noise " << decibels << " dB");
            std::vector<float> samples = clean;
            muffledduck::test::addNoise(samples, rms * std::pow(10.0, decibels / 20.0), 9);
            expectNotes(analyze(std::move(samples), 48000), notes, 4.0);
        }
    }
}

TEST(PitchAnalysis, FindsEightPlucksAlsoOnOnePitch) {
    constexpr std::array<double, 4> kStepsOfMelody{0.0, 1.0, 2.0, 5.0};
    for (const double first : {38.0, 50.0, 64.0}) {
        for (const double step : kStepsOfMelody) {
            SCOPED_TRACE(testing::Message() << "from " << first << ", step " << step);
            std::vector<MelodyNote> notes;
            for (int i = 0; i < 8; ++i) {
                const double start = 0.1 + 0.4 * i;
                notes.push_back({start, start + 0.4, first + step * (i < 4 ? i : 7 - i)});
            }
            EXPECT_EQ(analyze(guitar(notes, 48000.0, 3.4), 48000).notes.size(), 8u);
        }
    }
}

/// Two joined notes of 0.3 s, `cents` apart.
std::size_t countNotesOfPair(std::size_t sound, double first, double cents) {
    const std::array<MelodyNote, 2> notes{{{0.1, 0.4, first}, {0.4, 0.7, first + cents / 100.0}}};
    return analyze(kSounds[sound](notes, 48000.0, 0.8), 48000).notes.size();
}

TEST(PitchAnalysis, TellsNotesSeventyCentsApartButNotFifty) {
    for (const std::size_t s : {0u, 1u}) {
        for (const double first : {45.0, 57.2, 69.4}) {
            for (const double cents : {70.0, -70.0}) {
                EXPECT_EQ(countNotesOfPair(s, first, cents), 2u) << s << ", " << first << ", " << cents;
            }
            for (const double cents : {50.0, -50.0}) {
                EXPECT_EQ(countNotesOfPair(s, first, cents), 1u) << s << ", " << first << ", " << cents;
            }
        }
    }
}

TEST(PitchAnalysis, FindsOneNoteWithAVibrato) {
    for (const double cents : {50.0, 100.0}) {
        for (const double hz : {4.5, 5.5, 7.0}) {
            for (std::size_t s = 0; s < 2; ++s) {
                SCOPED_TRACE(testing::Message() << "sound " << s << ", " << cents << " cents, " << hz << " Hz");
                const std::array<MelodyNote, 1> notes{{{0.1, 2.1, 57.35, cents, hz}}};
                EXPECT_EQ(analyze(kSounds[s](notes, 44100.0, 2.2), 44100).notes.size(), 1u);
            }
        }
    }
}

TEST(PitchAnalysis, FindsNoNoteInNoiseOrSilence) {
    const PitchMap silence = analyze(std::vector<float>(5 * 48000, 0.0f), 48000);
    EXPECT_TRUE(silence.notes.empty());
    EXPECT_EQ(silence.clearSeconds, 0.0);
    EXPECT_EQ(silence.soundSeconds, 0.0);

    std::vector<float> white(5 * 48000, 0.0f);
    muffledduck::test::addNoise(white, 0.1, 17);
    const PitchMap noise = analyze(white, 48000);
    EXPECT_TRUE(noise.notes.empty());
    EXPECT_NEAR(noise.soundSeconds, 5.0, 0.05);

    // 100 s of noise whose color goes from high to low.
    for (std::uint32_t color = 0; color < 20; ++color) {
        const double pole = -0.9 + 0.095 * color;
        NormalRandom random(100 + color);
        std::vector<float> samples(5 * 48000);
        double value = 0.0;
        for (float& sample : samples) {
            value = pole * value + random.next();
            sample = static_cast<float>(0.1 * std::sqrt(1.0 - pole * pole) * value);
        }
        EXPECT_TRUE(analyze(std::move(samples), 48000).notes.empty()) << "pole " << pole;
    }
}

/// 4 s of notes, then `seconds` of noise.
PitchMap notesThenNoise(double seconds) {
    constexpr double kRate = 44100.0;
    std::vector<float> samples = voice(scale(55.0, 0.0, 0.5), kRate, 4.1);
    std::vector<float> noise(static_cast<std::size_t>(seconds * kRate), 0.0f);
    muffledduck::test::addNoise(noise, 0.1, 17);
    samples.insert(samples.end(), noise.begin(), noise.end());
    return analyze(std::move(samples), 44100);
}

TEST(PitchAnalysis, TellsWhetherTheNotesAreClearForHalfOfTheSound) {
    const PitchMap mostlyNoise = notesThenNoise(6.0);
    EXPECT_EQ(mostlyNoise.notes.size(), 8u);
    EXPECT_LT(mostlyNoise.clearSeconds, 0.5 * mostlyNoise.soundSeconds);
    const PitchMap mostlyNotes = notesThenNoise(2.0);
    EXPECT_EQ(mostlyNotes.notes.size(), 8u);
    EXPECT_GT(mostlyNotes.clearSeconds, 0.5 * mostlyNotes.soundSeconds);
}

/// 1 s of a tone of 200 Hz at a level of 0.2, then 1 s of it at `level`.
double soundSecondsWithAQuietSecond(float level) {
    std::vector<float> samples(32000);
    for (std::size_t n = 0; n < samples.size(); ++n) {
        const double value = std::sin(2.0 * std::numbers::pi * 200.0 * static_cast<double>(n) / 16000.0);
        samples[n] = static_cast<float>(value) * (n < 16000 ? 0.2f : level);
    }
    return analyze(std::move(samples), 16000).soundSeconds;
}

TEST(PitchAnalysis, CountsAsSoundWhatIsAboveThreePercentOfTheLoudFrames) {
    EXPECT_NEAR(soundSecondsWithAQuietSecond(0.2f * 0.025f), 1.0, 0.03);
    EXPECT_NEAR(soundSecondsWithAQuietSecond(0.2f * 0.035f), 2.0, 0.03);
}

TEST(PitchAnalysis, CountsEachFrameOfSoundForTheTimeFromItToTheNext) {
    // At 8050 Hz a frame is 81 samples, not 10 ms: 10 s of a tone are 994 frames of it.
    std::vector<float> samples(80500);
    for (std::size_t n = 0; n < samples.size(); ++n) {
        samples[n] =
            static_cast<float>(0.2 * std::sin(2.0 * std::numbers::pi * 200.0 * static_cast<double>(n) / 8050.0));
    }
    EXPECT_NEAR(analyze(std::move(samples), 8050).soundSeconds, 994 * 81 / 8050.0, 1e-9);
}

TEST(PitchAnalysis, CountsNoSoundUnderARmsOfOneThousandth) {
    std::vector<float> quiet(16000, 0.0f);
    muffledduck::test::addNoise(quiet, 0.0009, 3);
    EXPECT_LT(analyze(quiet, 16000).soundSeconds, 0.1);
    std::vector<float> audible(16000, 0.0f);
    muffledduck::test::addNoise(audible, 0.0012, 3);
    EXPECT_GT(analyze(audible, 16000).soundSeconds, 0.9);
}

TEST(PitchAnalysis, CutsAToneOfTwentyFiveSecondsIntoNotesOfTenAtMost) {
    const std::array<MelodyNote, 1> notes{{{0.1, 25.1, 45.0}}};
    const PitchMap map = analyze(sax(notes, 8000.0, 25.2), 8000);
    ASSERT_EQ(map.notes.size(), 3u);
    for (const Note& note : map.notes) {
        EXPECT_NEAR(note.midi, 45.0, 0.03);
        EXPECT_FALSE(note.joined);
        EXPECT_LE(map.marks[note.endMark - 1] - map.marks[note.firstMark], 10.0 * 8000);
    }
    EXPECT_NEAR(map.clearSeconds, 25.0, 0.1);
}

TEST(PitchAnalysis, GoesBySecondsOfFramesThenThePathThenTheRuns) {
    const std::array<MelodyNote, 2> notes{{{0.1, 0.8, 57.0}, {1.6, 2.3, 60.0}}};
    MemorySound sound(voice(notes, 16000.0, 2.5));  // 251 frames
    PitchAnalysis analysis(sound, 16000);
    EXPECT_EQ(analysis.progress(), 0.0f);
    std::vector<float> progress;
    while (!analysis.step()) {
        progress.push_back(analysis.progress());
        ASSERT_LT(progress.size(), 20u);
    }
    // 3 steps of frames, the path, the first run; the second run is the step that ends.
    ASSERT_EQ(progress.size(), 5u);
    EXPECT_NEAR(progress[0], 0.8f * 100 / 251, 1e-6f);
    EXPECT_NEAR(progress[1], 0.8f * 200 / 251, 1e-6f);
    EXPECT_NEAR(progress[2], 0.8f, 1e-6f);
    EXPECT_EQ(progress[3], progress[2]);
    EXPECT_NEAR(progress[4], 0.8f + 0.2f * 81 / 251, 0.005f);
    EXPECT_EQ(analysis.progress(), 1.0f);
    const std::size_t marks = analysis.map().marks.size();
    EXPECT_TRUE(analysis.step());
    EXPECT_EQ(analysis.progress(), 1.0f);
    EXPECT_EQ(analysis.map().marks.size(), marks);
    EXPECT_EQ(analysis.map().notes.size(), 2u);
}

TEST(PitchAnalysis, GivesAnEmptyMapForASoundShorterThanAFrame) {
    for (const std::size_t size : {0u, 1u, 100u}) {
        const PitchMap map = analyze(std::vector<float>(size, 0.3f), 48000);
        EXPECT_TRUE(map.notes.empty()) << size;
        EXPECT_TRUE(map.marks.empty()) << size;
    }
}

TEST(PitchAnalysis, RefusesARateOutside8000To192000) {
    MemorySound sound(std::vector<float>(1000, 0.0f));
    EXPECT_THROW(PitchAnalysis(sound, 0), std::invalid_argument);
    EXPECT_THROW(PitchAnalysis(sound, 7999), std::invalid_argument);
    EXPECT_THROW(PitchAnalysis(sound, 192001), std::invalid_argument);
    EXPECT_NO_THROW(PitchAnalysis(sound, 8000));
    EXPECT_NO_THROW(PitchAnalysis(sound, 192000));
}

/// A sound whose reading fails after `reads` calls.
class FailingSound final : public muffledduck::core::ISampleSource {
public:
    FailingSound(std::vector<float> samples, int reads) : m_sound(std::move(samples)), m_reads(reads) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_sound.numFrames(); }

    void read(std::uint64_t first, std::span<float> out) override {
        if (m_reads-- <= 0) {
            throw std::runtime_error("read failed");
        }
        m_sound.read(first, out);
    }

private:
    MemorySound m_sound;
    int m_reads;
};

TEST(PitchAnalysis, ThrowsWhatTheSoundThrows) {
    const std::array<MelodyNote, 1> notes{{{0.1, 2.3, 57.0}}};
    const std::vector<float> samples = voice(notes, 16000.0, 2.5);
    // 3 reads for the frames, then one for the run.
    for (const int reads : {0, 2, 3}) {
        FailingSound sound(samples, reads);
        PitchAnalysis analysis(sound, 16000);
        const auto finish = [&analysis] {
            while (!analysis.step()) {
            }
        };
        EXPECT_THROW(finish(), std::runtime_error) << reads;
        EXPECT_LT(analysis.progress(), 1.0f) << reads;
    }
}

}  // namespace
