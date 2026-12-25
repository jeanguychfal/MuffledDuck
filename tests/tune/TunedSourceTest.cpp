#include "muffledduck/tune/TunedSource.hpp"

#include "muffledduck/dsp/Fft.hpp"
#include "muffledduck/tune/PitchAnalysis.hpp"
#include "support/MelodySynth.hpp"
#include "support/PitchMeter.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <complex>
#include <limits>
#include <memory>
#include <numbers>
#include <stdexcept>
#include <vector>

namespace {

using muffledduck::test::meanCentsOff;
using muffledduck::test::measurePitch;
using muffledduck::test::MelodyNote;
using muffledduck::test::MemorySound;
using muffledduck::test::PitchReading;
using muffledduck::test::VoiceSettings;
using muffledduck::tune::Note;
using muffledduck::tune::NoteMove;
using muffledduck::tune::PitchAnalysis;
using muffledduck::tune::PitchMap;
using muffledduck::tune::TunedSource;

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

PitchMap analyze(const std::vector<float>& samples, std::uint32_t sampleRate) {
    MemorySound sound(samples);
    PitchAnalysis analysis(sound, sampleRate);
    while (!analysis.step()) {
    }
    return analysis.map();
}

TunedSource makeTuned(const std::vector<float>& samples, const PitchMap& map, std::span<const NoteMove> moves) {
    return TunedSource(std::make_unique<MemorySound>(samples), map, moves);
}

std::vector<float> readAll(TunedSource& source) {
    std::vector<float> out(static_cast<std::size_t>(source.numFrames()));
    source.read(0, out);
    return out;
}

std::vector<float> tune(const std::vector<float>& samples, const PitchMap& map, std::span<const NoteMove> moves) {
    TunedSource source = makeTuned(samples, map, moves);
    return readAll(source);
}

/// The move that takes the note to `target`.
NoteMove moveTo(const Note& note, double target, float flatten = 0.0f) {
    return {static_cast<float>(target - note.midi), flatten};
}

/// Every note to the nearest of the 12, then `semitones` further.
std::vector<NoteMove> nearest(const PitchMap& map, double semitones = 0.0, float flatten = 0.0f) {
    std::vector<NoteMove> moves;
    for (const Note& note : map.notes) {
        moves.push_back(moveTo(note, std::round(note.midi) + semitones, flatten));
    }
    return moves;
}

/// Samples [from, to) in seconds.
void expectSameSamples(const std::vector<float>& a, const std::vector<float>& b, double rate, double from, double to) {
    ASSERT_EQ(a.size(), b.size());
    const std::size_t first = static_cast<std::size_t>(from * rate);
    const std::size_t end = std::min(a.size(), static_cast<std::size_t>(to * rate));
    for (std::size_t n = first; n < end; ++n) {
        ASSERT_EQ(a[n], b[n]) << "frame " << n;
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The criteria, on synthesized sounds.

/// A major scale of 8 notes, 10 to 40 cents off.
std::vector<MelodyNote> scale(double first, double gap) {
    constexpr std::array<double, 8> kSteps{0.10, 1.60, 3.85, 5.40, 7.25, 9.35, 10.70, 12.22};
    std::vector<MelodyNote> notes;
    for (std::size_t i = 0; i < kSteps.size(); ++i) {
        const double start = 0.1 + (0.5 + gap) * static_cast<double>(i);
        notes.push_back({start, start + 0.5, first + kSteps[i]});
    }
    return notes;
}

// AC3 and AC7: the scales of ADR 0013, moved to the nearest note, against the notes that were synthesized.
TEST(TunedSource, PutsTheEightNotesOfAScaleInTuneWithinThreeCents) {
    for (const std::uint32_t rate : {8000u, 44100u, 48000u, 96000u}) {
        for (const double first : {40.0, 55.0, 69.0}) {
            if (rate == 8000u && first > 68.0) {
                continue;  // not one of the 66 cases
            }
            for (const double gap : {0.0, 0.080}) {
                for (std::size_t s = 0; s < kSounds.size(); ++s) {
                    SCOPED_TRACE(testing::Message()
                                 << "sound " << s << ", " << rate << " Hz, from " << first << ", gap " << gap);
                    const std::vector<MelodyNote> notes = scale(first, gap);
                    const std::vector<float> samples = kSounds[s](notes, rate, 0.2 + 8 * (0.5 + gap));
                    const PitchMap map = analyze(samples, rate);
                    ASSERT_EQ(map.notes.size(), notes.size());
                    const std::vector<float> out = tune(samples, map, nearest(map));
                    ASSERT_EQ(out.size(), samples.size());
                    for (std::size_t i = 0; i < notes.size(); ++i) {
                        const double target = std::round(notes[i].midi);
                        EXPECT_NEAR(meanCentsOff(out, rate, target, notes[i].start + 0.06, notes[i].end - 0.06), 0.0,
                                    3.0)
                            << "note " << i;
                    }
                }
            }
        }
    }
}

TEST(TunedSource, PutsNotesOfThreeTenthsOfASecondInTune) {
    for (std::size_t s = 0; s < kSounds.size(); ++s) {
        SCOPED_TRACE(s);
        std::vector<MelodyNote> notes;
        for (int i = 0; i < 8; ++i) {
            notes.push_back({0.1 + 0.3 * i, 0.4 + 0.3 * i, 55.0 + 2 * i + (i % 2 == 0 ? 0.35 : -0.3)});
        }
        const std::vector<float> samples = kSounds[s](notes, 44100.0, 2.6);
        const PitchMap map = analyze(samples, 44100);
        ASSERT_EQ(map.notes.size(), notes.size());
        const std::vector<float> out = tune(samples, map, nearest(map));
        for (std::size_t i = 0; i < notes.size(); ++i) {
            EXPECT_NEAR(meanCentsOff(out, 44100.0, 55.0 + 2.0 * static_cast<double>(i), notes[i].start + 0.06,
                                     notes[i].end - 0.06),
                        0.0, 3.0)
                << "note " << i;
        }
    }
}

struct Vibrato {
    std::size_t sound = 0;
    double cents = 0.0;
    double hz = 0.0;
    std::vector<float> samples;
    PitchMap map;
};

/// Notes of 2 s with a vibrato, 35 cents above A3.
std::vector<Vibrato> vibratos() {
    std::vector<Vibrato> result;
    for (std::size_t s = 0; s < 2; ++s) {
        for (const double cents : {50.0, 100.0}) {
            for (const double hz : {4.5, 5.5, 7.0}) {
                const std::array<MelodyNote, 1> notes{{{0.1, 2.1, 57.35, cents, hz}}};
                std::vector<float> samples = kSounds[s](notes, 44100.0, 2.2);
                PitchMap map = analyze(samples, 44100);
                result.push_back({s, cents, hz, std::move(samples), std::move(map)});
            }
        }
    }
    return result;
}

/// The highest reading less the lowest, in semitones.
double width(const std::vector<float>& samples, double midi, double from, double to) {
    const std::vector<PitchReading> readings = measurePitch(samples, 44100.0, midi, from, to);
    const auto [low, high] = std::minmax_element(
        readings.begin(), readings.end(), [](const PitchReading& a, const PitchReading& b) { return a.midi < b.midi; });
    return high->midi - low->midi;
}

// AC5.
TEST(TunedSource, KeepsTheWidthOfAVibratoThatIsOnlyMoved) {
    for (const Vibrato& vibrato : vibratos()) {
        SCOPED_TRACE(testing::Message() << "sound " << vibrato.sound << ", " << vibrato.cents << " cents, "
                                        << vibrato.hz << " Hz");
        ASSERT_EQ(vibrato.map.notes.size(), 1u);
        const std::vector<float> out = tune(vibrato.samples, vibrato.map, nearest(vibrato.map));
        const double ratio = width(out, 57.0, 0.4, 1.9) / width(vibrato.samples, 57.35, 0.4, 1.9);
        EXPECT_GT(ratio, 0.95);
        EXPECT_LT(ratio, 1.05);
        // The mean over whole turns of the vibrato.
        const double turns = std::floor(1.5 * vibrato.hz);
        EXPECT_NEAR(meanCentsOff(out, 44100.0, 57.0, 0.4, 0.4 + turns / vibrato.hz - 0.005), 0.0,
                    vibrato.cents > 60.0 ? 5.0 : 3.0);
    }
}

// AC6.
TEST(TunedSource, FlattensAVibrato) {
    for (const Vibrato& vibrato : vibratos()) {
        SCOPED_TRACE(testing::Message() << "sound " << vibrato.sound << ", " << vibrato.cents << " cents, "
                                        << vibrato.hz << " Hz");
        const std::vector<float> out = tune(vibrato.samples, vibrato.map, nearest(vibrato.map, 0.0, 1.0f));
        const double limit = vibrato.cents > 60.0 ? 10.0 : 6.0;
        for (const PitchReading& reading : measurePitch(out, 44100.0, 57.0, 0.4, 1.9)) {
            ASSERT_NEAR(100.0 * (reading.midi - 57.0), 0.0, limit) << reading.seconds << " s";
        }
    }
}

/// Three joined notes, off by 30, 20 and 10 cents.
std::vector<MelodyNote> threeNotes() { return {{0.2, 0.8, 57.3}, {0.8, 1.4, 59.2}, {1.4, 2.0, 61.1}}; }

// AC27, at the three ways a strength moves the notes that are not moved by hand.
TEST(TunedSource, MovesOneNoteByHandAndLeavesTheOthers) {
    const std::vector<MelodyNote> notes = threeNotes();
    for (std::size_t s = 0; s < kSounds.size(); ++s) {
        const std::vector<float> samples = kSounds[s](notes, 48000.0, 2.2);
        const PitchMap map = analyze(samples, 48000);
        ASSERT_EQ(map.notes.size(), 3u) << s;
        const std::array<std::vector<NoteMove>, 3> automatics{std::vector<NoteMove>(3), nearest(map),
                                                              nearest(map, 0.0, 1.0f)};
        for (std::size_t a = 0; a < automatics.size(); ++a) {
            const std::vector<float> before = tune(samples, map, automatics[a]);
            for (const double by : {-5.0, -3.0, -2.0, 2.0, 3.0, 5.0}) {
                SCOPED_TRACE(testing::Message() << "sound " << s << ", strength " << a << ", moved by " << by);
                std::vector<NoteMove> moves = automatics[a];
                moves[1] = moveTo(map.notes[1], 59.0 + by, moves[1].flatten);
                const std::vector<float> out = tune(samples, map, moves);
                EXPECT_NEAR(meanCentsOff(out, 48000.0, 59.0 + by, 0.9, 1.3), 0.0, 3.0);
                expectSameSamples(out, before, 48000.0, 0.0, 0.7);
                EXPECT_NEAR(meanCentsOff(out, 48000.0, 61.0, 1.5, 1.9), meanCentsOff(before, 48000.0, 61.0, 1.5, 1.9),
                            2.0);
            }
        }
    }
}

// AC28.
TEST(TunedSource, GivesANoteWithoutAMoveItsOwnPitchBesideMovedNotes) {
    const std::vector<MelodyNote> notes = threeNotes();
    for (std::size_t s = 0; s < kSounds.size(); ++s) {
        SCOPED_TRACE(s);
        const std::vector<float> samples = kSounds[s](notes, 48000.0, 2.2);
        const PitchMap map = analyze(samples, 48000);
        ASSERT_EQ(map.notes.size(), 3u);
        std::vector<NoteMove> moves = nearest(map, 3.0, 1.0f);
        moves[1] = NoteMove{};
        const std::vector<float> out = tune(samples, map, moves);
        EXPECT_NEAR(meanCentsOff(out, 48000.0, 59.0, 0.9, 1.3), meanCentsOff(samples, 48000.0, 59.0, 0.9, 1.3), 2.0);
    }
}

TEST(TunedSource, GivesTheRecordingWhereNoNoteIsMoved) {
    const std::vector<MelodyNote> notes{{0.1, 0.6, 57.3}, {0.9, 1.4, 59.2}};
    const std::vector<float> samples = voice(notes, 44100.0, 1.5);
    const PitchMap map = analyze(samples, 44100);
    ASSERT_EQ(map.notes.size(), 2u);
    EXPECT_EQ(tune(samples, map, std::vector<NoteMove>(2)), samples);

    // A phrase without a move passes as it is, beside one that is moved.
    const std::vector<float> second = tune(samples, map, std::vector<NoteMove>{{}, {2.0f, 0.0f}});
    expectSameSamples(second, samples, 44100.0, 0.0, 0.89);
    EXPECT_NE(second, samples);
    const std::vector<float> first = tune(samples, map, std::vector<NoteMove>{{0.0f, 1.0f}, {}});
    expectSameSamples(first, samples, 44100.0, 0.61, 1.5);
    EXPECT_NE(first, samples);
}

// AC8: noise and silence after the notes are not changed.
TEST(TunedSource, LeavesNoiseAndSilenceAsTheyAre) {
    std::vector<float> samples = voice(scale(55.0, 0.0), 44100.0, 4.2);
    std::vector<float> noise(44100, 0.0f);
    muffledduck::test::addNoise(noise, 0.1, 17);
    samples.insert(samples.end(), noise.begin(), noise.end());
    samples.resize(samples.size() + 22050, 0.0f);
    const PitchMap map = analyze(samples, 44100);
    ASSERT_EQ(map.notes.size(), 8u);
    const std::vector<float> out = tune(samples, map, nearest(map, 3.0));
    EXPECT_NE(out, samples);
    expectSameSamples(out, samples, 44100.0, 4.2, 6.0);
    expectSameSamples(out, samples, 44100.0, 0.0, 0.09);
}

/// The levels of the harmonics of `f0` below 4200 Hz, in dB: a Hann window of 8192 frames, 4 bins on each side.
struct Harmonic {
    double frequency = 0.0;
    double decibels = 0.0;
};

std::vector<Harmonic> harmonics(const std::vector<float>& samples, double rate, double f0, double from, double to) {
    constexpr std::size_t kSize = 8192;
    const muffledduck::dsp::Fft fft(kSize);
    std::vector<double> power(kSize / 2, 0.0);
    std::vector<std::complex<float>> data(kSize);
    const std::size_t end = static_cast<std::size_t>(to * rate);
    for (std::size_t start = static_cast<std::size_t>(from * rate); start + kSize <= end; start += kSize / 4) {
        for (std::size_t i = 0; i < kSize; ++i) {
            const double window = 0.5 - 0.5 * std::cos(2.0 * std::numbers::pi * static_cast<double>(i) / kSize);
            data[i] = {samples[start + i] * static_cast<float>(window), 0.0f};
        }
        fft.forward(data);
        for (std::size_t i = 0; i < power.size(); ++i) {
            power[i] += std::norm(data[i]);
        }
    }
    std::vector<Harmonic> result;
    for (int k = 1; k * f0 < 4200.0; ++k) {
        const std::size_t bin = static_cast<std::size_t>(std::llround(k * f0 * kSize / rate));
        double sum = 1e-12;
        for (std::size_t i = bin < 4 ? 0 : bin - 4; i <= bin + 4; ++i) {
            sum += power[i];
        }
        result.push_back({k * f0, 10.0 * std::log10(sum)});
    }
    return result;
}

/// How far the formants moved, in percent: the stretch of the frequency axis that fits the harmonics of a sound best to
/// the reference, linear between its harmonics.
double formantShift(const std::vector<Harmonic>& sound, const std::vector<Harmonic>& reference, double low,
                    double high) {
    const auto referenceAt = [&reference](double frequency) {
        std::size_t i = 0;
        while (i + 2 < reference.size() && reference[i + 1].frequency < frequency) {
            ++i;
        }
        const Harmonic& a = reference[i];
        const Harmonic& b = reference[i + 1];
        const double w = std::clamp((frequency - a.frequency) / (b.frequency - a.frequency), 0.0, 1.0);
        return (1.0 - w) * a.decibels + w * b.decibels;
    };
    double best = std::numeric_limits<double>::infinity();
    double shift = 0.0;
    for (double stretch = 0.8; stretch <= 1.25; stretch += 0.0025) {
        double sum = 0.0;
        double squares = 0.0;
        int count = 0;
        for (const Harmonic& harmonic : sound) {
            if (harmonic.frequency >= low && harmonic.frequency <= high) {
                const double difference = harmonic.decibels - referenceAt(harmonic.frequency / stretch);
                sum += difference;
                squares += difference * difference;
                ++count;
            }
        }
        const double variance = squares / count - (sum / count) * (sum / count);
        if (variance < best) {
            best = variance;
            shift = 100.0 * (stretch - 1.0);
        }
    }
    return shift;
}

double hertz(double midi) { return muffledduck::test::midiToHz(midi); }

double rms(const std::vector<float>& samples, double rate, double from, double to) {
    double sum = 0.0;
    for (std::size_t n = static_cast<std::size_t>(from * rate); n < static_cast<std::size_t>(to * rate); ++n) {
        sum += static_cast<double>(samples[n]) * samples[n];
    }
    return std::sqrt(sum / ((to - from) * rate));
}

double largestStep(const std::vector<float>& samples) {
    double largest = 0.0;
    for (std::size_t n = 1; n < samples.size(); ++n) {
        largest = std::max(largest, static_cast<double>(std::fabs(samples[n] - samples[n - 1])));
    }
    return largest;
}

// AC8: formants, over the 70 cases of ADR 0013. Also the level, and no click, for moves of 2 and of 5.
TEST(TunedSource, KeepsTheFormantsTheLevelAndNoClickOfAVoice) {
    constexpr double kRate = 48000.0;
    const VoiceSettings settings{.jitter = 0.002, .breath = 0.001};
    const std::array<MelodyNote, 1> buzz{{{0.05, 3.0, 69.0 + 12.0 * std::log2(40.0 / 440.0)}}};
    const std::vector<Harmonic> reference =
        harmonics(muffledduck::test::synthVoice(buzz, kRate, 3.1, settings), kRate, 40.0, 0.3, 2.8);
    std::vector<double> firstTwo;  // how far the first two formants moved, in percent, one for each case
    for (int i = 0; i <= 34; ++i) {
        const double midi = 43.0 + 0.5 * i;
        const std::array<MelodyNote, 1> notes{{{0.1, 1.6, midi}}};
        const std::vector<float> samples = muffledduck::test::synthVoice(notes, kRate, 1.8, settings);
        const PitchMap map = analyze(samples, 48000);
        ASSERT_EQ(map.notes.size(), 1u) << midi;
        // Every sixth pitch and C4 are moved by 5 as well, where the formants have no limit.
        for (const float by : {-5.0f, -2.0f, 2.0f, 5.0f}) {
            const bool small = std::fabs(by) < 3.0f;
            if (!small && i % 6 != 0 && i != 34) {
                continue;
            }
            SCOPED_TRACE(testing::Message() << midi << " moved by " << by);
            const std::vector<float> out = tune(samples, map, std::array{NoteMove{by, 0.0f}});
            if (small) {
                const std::vector<Harmonic> found = harmonics(out, kRate, hertz(midi + by), 0.3, 1.4);
                EXPECT_NEAR(formantShift(found, reference, 200.0, 4200.0), 0.0, 3.0);
                firstTwo.push_back(std::fabs(formantShift(found, reference, 350.0, 1700.0)));
            }
            EXPECT_NEAR(20.0 * std::log10(rms(out, kRate, 0.3, 1.4) / rms(samples, kRate, 0.3, 1.4)), 0.0,
                        small ? 2.0 : 2.5);
            EXPECT_LT(largestStep(out), 1.2 * largestStep(samples));
        }
    }
    // The first two alone: the band holds few harmonics, so their limits are over all the cases (ADR 0013).
    ASSERT_EQ(firstTwo.size(), 70u);
    std::sort(firstTwo.begin(), firstTwo.end());
    EXPECT_LE((firstTwo[34] + firstTwo[35]) / 2.0, 2.0);
    EXPECT_LE(std::count_if(firstTwo.begin(), firstTwo.end(), [](double shift) { return shift > 5.0; }), 8);
    EXPECT_LE(firstTwo.back(), 8.5);
}

/// The time of the largest rise of the energy of the differences over 2 ms, within 25 ms of `seconds`.
double attackNear(const std::vector<float>& samples, double rate, double seconds) {
    const std::size_t length = static_cast<std::size_t>(0.002 * rate);
    double best = -1.0;
    double when = 0.0;
    for (double time = seconds - 0.025; time < seconds + 0.025; time += 0.00025) {
        const std::size_t at = static_cast<std::size_t>(time * rate);
        double rise = 0.0;
        for (std::size_t n = 0; n < length; ++n) {
            const double before = static_cast<double>(samples[at - length + n]) - samples[at - length + n - 1];
            const double after = static_cast<double>(samples[at + n]) - samples[at + n - 1];
            rise += after * after - before * before;
        }
        if (rise > best) {
            best = rise;
            when = time;
        }
    }
    return when;
}

// AC7: 80 guitar melodies, D2 to E5.
TEST(TunedSource, DoesNotMoveTheAttacksOfPlucks) {
    constexpr double kRate = 48000.0;
    for (int start = 38; start <= 76; start += 2) {
        for (const int step : {0, 1, 2, 5}) {
            std::vector<MelodyNote> notes;
            for (int i = 0; i < 8; ++i) {
                notes.push_back({0.2 + 0.4 * i, 0.6 + 0.4 * i, start + (i % 3) * step + 0.3});
            }
            const std::vector<float> samples = guitar(notes, kRate, 3.5);
            const PitchMap map = analyze(samples, 48000);
            ASSERT_EQ(map.notes.size(), 8u) << start << ", step " << step;
            for (const double by : {-5.0, -2.0, 0.0, 2.0, 5.0}) {
                SCOPED_TRACE(testing::Message() << "from " << start << ", step " << step << ", moved by " << by);
                const std::vector<float> out = tune(samples, map, nearest(map, by));
                ASSERT_EQ(out.size(), samples.size());
                for (const MelodyNote& note : notes) {
                    EXPECT_NEAR(attackNear(out, kRate, note.start), attackNear(samples, kRate, note.start), 0.005)
                        << note.start << " s";
                }
            }
        }
    }
}

/// When the level over 15 ms first reaches half of the highest level of the note.
double startOfNote(const std::vector<float>& samples, double rate, double seconds) {
    const auto level = [&](double time) { return rms(samples, rate, time - 0.0075, time + 0.0075); };
    double peak = 0.0;
    for (double time = seconds + 0.1; time < seconds + 0.3; time += 0.002) {
        peak = std::max(peak, level(time));
    }
    for (double time = seconds - 0.03; time < seconds + 0.3; time += 0.00025) {
        if (level(time) > 0.5 * peak) {
            return time;
        }
    }
    return 0.0;
}

TEST(TunedSource, DoesNotMoveTheStartOfAPhraseOfAVoiceOrASax) {
    constexpr double kRate = 48000.0;
    for (std::size_t s = 0; s < 2; ++s) {
        for (const double first : {38.0, 50.0, 62.0, 74.0, 84.0}) {
            std::vector<MelodyNote> notes;
            for (int i = 0; i < 4; ++i) {
                notes.push_back({0.2 + 0.6 * i, 0.7 + 0.6 * i, first + (i % 3) * 2 + 0.3, 50.0});
            }
            const std::vector<float> samples = kSounds[s](notes, kRate, 2.6);
            const PitchMap map = analyze(samples, 48000);
            ASSERT_EQ(map.notes.size(), 4u) << s << ", " << first;  // no false attack
            for (const double by : {-2.0, 2.0}) {
                const std::vector<float> out = tune(samples, map, nearest(map, by));
                for (const MelodyNote& note : notes) {
                    EXPECT_NEAR(startOfNote(out, kRate, note.start), startOfNote(samples, kRate, note.start), 0.007)
                        << "sound " << s << ", from " << first << ", by " << by << ", at " << note.start;
                }
            }
        }
    }
}

// AC11: any blocks and any order.
TEST(TunedSource, GivesTheSameSamplesInAnyBlocksAndAnyOrder) {
    const std::vector<MelodyNote> notes{{0.05, 0.4, 45.3}, {0.4, 0.75, 52.2}, {0.75, 1.1, 49.1}, {1.2, 1.5, 57.4}};
    for (std::size_t s = 0; s < kSounds.size(); ++s) {
        const std::vector<float> samples = kSounds[s](notes, 44100.0, 1.6);
        const PitchMap map = analyze(samples, 44100);
        ASSERT_FALSE(map.notes.empty());
        for (const double by : {-7.0, 5.0}) {
            TunedSource source = makeTuned(samples, map, nearest(map, by, 0.5f));
            const std::vector<float> whole = readAll(source);
            EXPECT_NE(whole, samples);
            for (const std::size_t block : {1u, 77u, 1000u, 48000u}) {
                SCOPED_TRACE(testing::Message() << "sound " << s << ", by " << by << ", blocks of " << block);
                std::vector<float> forwards(samples.size(), 9.0f);
                for (std::size_t first = 0; first < forwards.size(); first += block) {
                    source.read(first,
                                std::span<float>(forwards).subspan(first, std::min(block, forwards.size() - first)));
                }
                EXPECT_EQ(forwards, whole);
                std::vector<float> backwards(samples.size(), 9.0f);
                for (std::size_t end = backwards.size(); end > 0;) {
                    const std::size_t length = std::min(block, end);
                    end -= length;
                    source.read(end, std::span<float>(backwards).subspan(end, length));
                }
                EXPECT_EQ(backwards, whole);
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The formulas, on maps made by hand.

constexpr std::uint32_t kRate = 16000;
constexpr std::size_t kLength = 5000;
constexpr double kPeriod = 100.0;  // frames: 160 Hz
const double kMidi = 69.0 + 12.0 * std::log2(kRate / kPeriod / 440.0);

/// Notes of `counts` marks, 100 frames apart from frame 1000 on, all of one pitch and joined.
PitchMap handMap(std::initializer_list<std::uint32_t> counts) {
    PitchMap map;
    map.sampleRate = kRate;
    map.numFrames = kLength;
    for (const std::uint32_t count : counts) {
        const std::uint32_t first = static_cast<std::uint32_t>(map.marks.size());
        for (std::uint32_t i = 0; i < count; ++i) {
            map.marks.push_back(1000.0 + kPeriod * static_cast<double>(map.marks.size()));
            map.pitches.push_back(static_cast<float>(kMidi));
        }
        map.notes.push_back({first, first + count, kMidi, first > 0});
    }
    return map;
}

/// A short pulse on each mark: moved whole, it shows where the plan puts each grain.
std::vector<float> pulses(const PitchMap& map) {
    std::vector<float> samples(static_cast<std::size_t>(map.numFrames), 0.0f);
    for (const double mark : map.marks) {
        for (int n = -5; n <= 5; ++n) {
            samples[static_cast<std::size_t>(std::llround(mark) + n)] =
                static_cast<float>(0.5 + 0.5 * std::cos(std::numbers::pi * n / 6.0));
        }
    }
    return samples;
}

/// The places of the pulses of `samples`, to a fraction of a frame.
std::vector<double> peaks(const std::vector<float>& samples) {
    std::vector<double> found;
    for (std::size_t n = 1; n + 1 < samples.size(); ++n) {
        const double left = samples[n - 1];
        const double middle = samples[n];
        const double right = samples[n + 1];
        if (middle > 0.5 && middle >= left && middle > right) {
            found.push_back(static_cast<double>(n) + 0.5 * (left - right) / (left - 2.0 * middle + right));
        }
    }
    return found;
}

double semitonesForPeriod(double period) { return 12.0 * std::log2(kPeriod / period); }

void expectPlaces(const std::vector<double>& found, const std::vector<double>& wanted) {
    ASSERT_EQ(found.size(), wanted.size());
    for (std::size_t i = 0; i < wanted.size(); ++i) {
        EXPECT_NEAR(found[i], wanted[i], 0.6) << "pulse " << i;
    }
}

TEST(TunedSource, PutsAGrainEveryNewPeriodAndEndsOnTheLastMark) {
    const PitchMap map = handMap({11});  // marks 1000 to 2000
    const std::vector<float> samples = pulses(map);
    // Periods of 80 and of 99 frames. A grain within half a period of the last mark is left out.
    for (const double period : {80.0, 99.0, 130.0}) {
        SCOPED_TRACE(period);
        const std::vector<float> out =
            tune(samples, map, std::array{NoteMove{static_cast<float>(semitonesForPeriod(period)), 0.0f}});
        std::vector<double> wanted;
        for (double at = 1000.0; at <= 2000.0 - period / 2.0 + 0.01; at += period) {
            wanted.push_back(at);
        }
        wanted.push_back(2000.0);
        expectPlaces(peaks(out), wanted);
    }
}

TEST(TunedSource, MakesThePeriodsEvenAsFarAsTheNoteIsFlattened) {
    PitchMap map = handMap({21});
    // Marks 96 and 104 frames apart by turns, at the pitch of 100.
    for (std::size_t i = 1; i < map.marks.size(); i += 2) {
        map.marks[i] -= 4.0;
    }
    const std::vector<float> samples = pulses(map);
    for (const double flatten : {0.5, 1.0}) {
        SCOPED_TRACE(flatten);
        const std::vector<double> found =
            peaks(tune(samples, map, std::array{NoteMove{0.0f, static_cast<float>(flatten)}}));
        ASSERT_EQ(found.size(), map.marks.size());
        for (std::size_t i = 1; i + 1 < found.size(); ++i) {
            const double own = map.marks[i] - map.marks[i - 1];
            EXPECT_NEAR(found[i] - found[i - 1], (1.0 - flatten) * own + flatten * kPeriod, 1.0) << i;
        }
    }
}

TEST(TunedSource, FlattensTowardsThePitchOfTheNote) {
    PitchMap map = handMap({21});
    // The marks say a semitone above the note: flat, the periods are those of the note.
    for (float& pitch : map.pitches) {
        pitch += 1.0f;
    }
    const double noteMidi = map.notes[0].midi;
    const std::vector<double> found = peaks(tune(pulses(map), map, std::array{NoteMove{0.0f, 1.0f}}));
    const double wanted = kRate / hertz(noteMidi);
    ASSERT_GT(found.size(), 10u);
    for (std::size_t i = 1; i + 1 < found.size(); ++i) {
        EXPECT_NEAR(found[i] - found[i - 1], wanted, 1.0) << i;
    }
}

/// The distance from each pulse to the next, against the shift in semitones at the mark nearest to it, over a passage
/// from one joined note to the next that starts at `start` and takes `half` frames on each side.
void expectRamp(const PitchMap& map, const std::vector<NoteMove>& moves, double start, double half) {
    const std::vector<double> found = peaks(tune(pulses(map), map, moves));
    ASSERT_GT(found.size(), 10u);
    for (std::size_t i = 0; i + 2 < found.size(); ++i) {
        const double mark = 1000.0 + kPeriod * std::floor((found[i] - 1000.0) / kPeriod + 0.5);
        const double place = std::clamp((mark - start) / half, -1.0, 1.0);
        const double weight = 0.5 + 0.5 * std::sin(std::numbers::pi / 2.0 * place);
        const double semitones = (1.0 - weight) * moves[0].semitones + weight * moves[1].semitones;
        EXPECT_NEAR(found[i + 1] - found[i], kPeriod * std::exp2(-semitones / 12.0), 0.7)
            << "pulse " << i << " at " << found[i];
    }
}

TEST(TunedSource, GoesFromOneJoinedNoteToTheNextOverThirtyMilliseconds) {
    // 30 ms are 480 frames. Both notes are long enough for it.
    expectRamp(handMap({16, 16}), {{-2.0f, 0.0f}, {5.0f, 0.0f}}, 2600.0, 480.0);
    // Half as long when the two notes are half flattened on average.
    expectRamp(handMap({16, 16}), {{-2.0f, 0.4f}, {5.0f, 0.6f}}, 2600.0, 240.0);
}

TEST(TunedSource, TakesNoMoreThanAThirdOfANoteForThePassage) {
    // The note before lasts 600 frames to the start of the next: 200 on each side.
    expectRamp(handMap({6, 20}), {{-2.0f, 0.0f}, {5.0f, 0.0f}}, 1600.0, 200.0);
    // The note after lasts 600 frames from its first mark to its last.
    expectRamp(handMap({20, 7}), {{-2.0f, 0.0f}, {5.0f, 0.0f}}, 3000.0, 200.0);
}

TEST(TunedSource, DoesNotGoFromANoteToOneThatIsNotJoinedToIt) {
    PitchMap map = handMap({10, 10});
    map.notes[1].joined = false;
    const std::vector<double> found = peaks(tune(pulses(map), map, std::array{NoteMove{}, NoteMove{12.0f, 0.0f}}));
    // The first note as recorded, then the second at half its periods from its first mark.
    std::vector<double> wanted;
    for (double at = 1000.0; at < 1950.0; at += kPeriod) {
        wanted.push_back(at);
    }
    for (double at = 2000.0; at < 2901.0; at += 50.0) {
        wanted.push_back(at);
    }
    expectPlaces(found, wanted);
}

/// The share of the grain on the left at frame n of the stretch from `left` to `right`.
double share(double n, double left, double right) {
    const double u = std::clamp(((n - left) / (right - left) - 0.3) / 0.7, 0.0, 1.0);
    return 0.5 + 0.5 * std::cos(std::numbers::pi * u);
}

/// What the sound is when its grains are at every `period` from 1000 to the last mark, each taken from the nearest
/// mark: `x` is the recording at a fraction of a frame.
template <typename Sound>
void expectGrains(const std::vector<float>& out, double period, const Sound& x, double tolerance) {
    std::vector<double> grains;
    for (double at = 1000.0; at <= 2000.0 - period / 2.0; at += period) {
        grains.push_back(at);
    }
    grains.push_back(2000.0);
    // Of two marks as near, the later one.
    const auto shift = [](double at) { return at - 100.0 * std::floor(at / 100.0 + 0.5); };
    for (std::size_t k = 0; k + 1 < grains.size(); ++k) {
        const double left = grains[k];
        const double right = grains[k + 1];
        for (int n = static_cast<int>(std::ceil(left)); n < static_cast<int>(std::ceil(right)); ++n) {
            const double g = share(n, left, right);
            const double wanted = g * x(n - shift(left)) + (1.0 - g) * x(n - shift(right));
            ASSERT_NEAR(out[static_cast<std::size_t>(n)], wanted, tolerance) << "frame " << n;
        }
    }
}

TEST(TunedSource, FadesFromEachGrainToTheNextAfterThreeTenthsOfTheWay) {
    const PitchMap map = handMap({11});
    const auto x = [](double n) { return 1e-4 * n; };
    std::vector<float> samples(kLength);
    for (std::size_t n = 0; n < samples.size(); ++n) {
        samples[n] = static_cast<float>(x(static_cast<double>(n)));
    }
    // An octave up: every other grain is half way between two marks, and takes the later one.
    const std::vector<float> out = tune(samples, map, std::array{NoteMove{12.0f, 0.0f}});
    expectGrains(out, 50.0, x, 2e-5);
    expectSameSamples(out, samples, 1.0, 0.0, 1000.0);
    expectSameSamples(out, samples, 1.0, 2000.0, 5000.0);
}

TEST(TunedSource, ReadsBetweenTheFramesOfTheRecording) {
    const PitchMap map = handMap({11});
    const auto x = [](double n) { return 0.5 * std::sin(2.0 * std::numbers::pi * 0.3 * n); };
    std::vector<float> samples(kLength);
    for (std::size_t n = 0; n < samples.size(); ++n) {
        samples[n] = static_cast<float>(x(static_cast<double>(n)));
    }
    const double semitones = static_cast<float>(semitonesForPeriod(83.3));
    const std::vector<float> out = tune(samples, map, std::array{NoteMove{static_cast<float>(semitones), 0.0f}});
    // 256 fractions of a frame: at 0.3 cycles each frame, up to 0.002 of error.
    expectGrains(out, kPeriod * std::exp2(-semitones / 12.0), x, 0.0025);
}

/// The weight of the frame `distance` frames from the place read: a sinc in a Kaiser window of 16 frames, beta 7.
double kernelWeight(double distance) {
    const auto bessel = [](double value) {
        double sum = 1.0;
        double term = 1.0;
        for (int k = 1; k < 40; ++k) {
            term *= value / (2.0 * k) * value / (2.0 * k);
            sum += term;
        }
        return sum;
    };
    const double relative = distance / 8.0;
    if (std::fabs(relative) >= 1.0) {
        return 0.0;
    }
    const double sinc = distance == 0.0 ? 1.0 : std::sin(std::numbers::pi * distance) / (std::numbers::pi * distance);
    return sinc * bessel(7.0 * std::sqrt(1.0 - relative * relative));
}

TEST(TunedSource, InterpolatesWithSixteenPointsInAKaiserWindowAt256Fractions) {
    const PitchMap map = handMap({11});
    // One frame of sound: what comes out around it is the interpolation itself.
    constexpr int kImpulse = 1100;
    std::vector<float> samples(kLength, 0.0f);
    samples[kImpulse] = 1.0f;
    const double semitones = static_cast<float>(semitonesForPeriod(90.298));
    const double period = kPeriod * std::exp2(-semitones / 12.0);
    const std::vector<float> out = tune(samples, map, std::array{NoteMove{static_cast<float>(semitones), 0.0f}});
    // The grain at 1000 + period takes the mark 1100: it is heard `shift` frames later, and whole for 0.3 period.
    const double at = 1000.0 + period;
    const double shift = std::round((at - 1100.0) * 256.0) / 256.0;
    double sum = 0.0;
    const double fraction = std::ceil(-shift) + shift;  // of a frame, from the frame before the place read
    for (int i = -8; i < 8; ++i) {
        sum += kernelWeight(i + fraction);
    }
    for (int n = static_cast<int>(std::ceil(at)); n < static_cast<int>(at + 0.3 * period); ++n) {
        const double distance = kImpulse - (n - shift);
        ASSERT_NEAR(out[static_cast<std::size_t>(n)], kernelWeight(distance) / sum, 1e-6) << "frame " << n;
    }
}

TEST(TunedSource, IsSilentBeyondTheEndsOfTheRecording) {
    PitchMap map;
    map.sampleRate = kRate;
    map.numFrames = 1000;
    for (int i = 0; i < 10; ++i) {
        map.marks.push_back(0.25 + 111.0 * i);
        map.pitches.push_back(static_cast<float>(kMidi));
    }
    map.notes.push_back({0, 10, kMidi, false});
    const std::vector<float> samples(1000, 0.5f);
    for (const float semitones : {-12.0f, -3.0f, 3.0f, 12.0f}) {
        const std::vector<float> out = tune(samples, map, std::array{NoteMove{semitones, 0.0f}});
        for (const float value : out) {
            ASSERT_LE(std::fabs(value), 0.6f);
        }
    }
}

TEST(TunedSource, CopiesWhatItNeedsOfTheMapAndTheMoves) {
    std::vector<float> samples;
    std::unique_ptr<TunedSource> source;
    std::vector<float> wanted;
    {
        PitchMap map = handMap({11});
        samples = pulses(map);
        std::vector<NoteMove> moves{{3.0f, 0.0f}};
        wanted = tune(samples, map, moves);
        source = std::make_unique<TunedSource>(std::make_unique<MemorySound>(samples), map, moves);
        map = PitchMap{};
        moves.assign(1, {});
    }
    EXPECT_EQ(source->numFrames(), kLength);
    EXPECT_EQ(readAll(*source), wanted);
    source->read(kLength, std::span<float>{});
}

TEST(TunedSource, GivesAMapWithoutNotesAsTheRecording) {
    PitchMap map;
    map.sampleRate = kRate;
    map.numFrames = 100;
    std::vector<float> samples(100);
    muffledduck::test::addNoise(samples, 0.1, 3);
    EXPECT_EQ(tune(samples, map, {}), samples);
}

// What a read needs beyond its range, and beyond the ends of the recording, must not depend on what was read before.
TEST(TunedSource, GivesTheSameSamplesInRangesOfMixedSizesUpToBothEndsOfTheRecording) {
    constexpr std::size_t kFrames = 8001;
    PitchMap map;
    map.sampleRate = kRate;
    map.numFrames = kFrames;
    for (int i = 0; i <= 20; ++i) {
        map.marks.push_back(400.0 * i);  // the first at 0, the last at numFrames - 1
        map.pitches.push_back(static_cast<float>(kMidi));
    }
    map.notes = {{0, 7, kMidi, false}, {7, 14, kMidi, true}, {14, 21, kMidi, true}};
    std::vector<float> samples(kFrames, 0.0f);
    muffledduck::test::addNoise(samples, 0.2, 5);

    for (const float by : {12.0f, -12.0f}) {
        SCOPED_TRACE(by);
        TunedSource source = makeTuned(samples, map, std::vector<NoteMove>{{by, 0.0f}, {-by, 0.0f}, {by, 0.0f}});
        const std::vector<float> whole = readAll(source);
        for (const std::size_t block : {1u, 63u, 400u, 1000u, 3001u}) {
            SCOPED_TRACE(testing::Message() << "blocks of " << block);
            // In steps of 37 blocks, around and around: every block once, neither forwards nor backwards.
            const std::size_t blocks = (kFrames + block - 1) / block;
            const std::size_t stride = blocks % 37 == 0 ? 1 : 37;
            std::vector<float> out(kFrames, 9.0f);
            for (std::size_t i = 0; i < blocks; ++i) {
                const std::size_t first = i * stride % blocks * block;
                source.read(first, std::span<float>(out).subspan(first, std::min(block, kFrames - first)));
            }
            ASSERT_EQ(out, whole);
        }
        // The start and the end, each just after a read of the middle.
        for (const std::size_t length : {1u, 9u, 150u, 800u}) {
            for (const std::size_t first : {std::size_t{0}, kFrames - length}) {
                SCOPED_TRACE(testing::Message() << length << " frames from " << first);
                std::vector<float> middle(3000);
                source.read(2000, middle);
                std::vector<float> out(length, 9.0f);
                source.read(first, out);
                for (std::size_t n = 0; n < length; ++n) {
                    ASSERT_EQ(out[n], whole[first + n]) << "frame " << first + n;
                }
            }
        }
    }
}

/// A sound that cannot be read.
class FailingSound final : public muffledduck::core::ISampleSource {
public:
    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return kLength; }
    void read(std::uint64_t, std::span<float>) override { throw std::runtime_error("read failed"); }
};

TEST(TunedSource, ThrowsWhatTheSoundThrows) {
    const PitchMap map = handMap({11});
    for (const float semitones : {0.0f, 2.0f}) {
        TunedSource source(std::make_unique<FailingSound>(), map, std::array{NoteMove{semitones, 0.0f}});
        std::vector<float> out(10);
        EXPECT_THROW(source.read(0, out), std::runtime_error);
    }
}

void expectRefused(const PitchMap& map, const std::vector<NoteMove>& moves) {
    EXPECT_THROW(TunedSource(std::make_unique<MemorySound>(std::vector<float>(kLength)), map, moves),
                 std::invalid_argument);
}

TEST(TunedSource, RefusesNoSoundAMapOfAnotherLengthAndAnotherNumberOfMoves) {
    const PitchMap map = handMap({5, 5});
    const std::vector<NoteMove> moves(2);
    EXPECT_THROW(TunedSource(nullptr, map, moves), std::invalid_argument);
    EXPECT_NO_THROW(makeTuned(std::vector<float>(kLength), map, moves));
    for (const std::size_t length : {kLength - 1, kLength + 1}) {
        EXPECT_THROW(makeTuned(std::vector<float>(length), map, moves), std::invalid_argument) << length;
    }
    expectRefused(map, std::vector<NoteMove>(1));
    expectRefused(map, std::vector<NoteMove>(3));
}

TEST(TunedSource, RefusesMarksThatDoNotIncreaseOrAreOutsideTheSound) {
    const std::vector<NoteMove> moves(1);
    const double last = static_cast<double>(kLength);
    for (const auto& [index, value] : {std::pair{3, 1200.0}, std::pair{3, 1100.0}, std::pair{0, -0.5},
                                       std::pair{4, last}, std::pair{2, std::nan("")}}) {
        PitchMap map = handMap({5});
        map.marks[static_cast<std::size_t>(index)] = value;
        SCOPED_TRACE(testing::Message() << index << ": " << value);
        expectRefused(map, moves);
    }
    PitchMap edges = handMap({5});
    edges.marks.front() = 0.0;
    edges.marks.back() = last - 0.5;
    EXPECT_NO_THROW(makeTuned(std::vector<float>(kLength), edges, moves));
}

TEST(TunedSource, RefusesNotOnePitchForEachMarkAndNotesThatLeaveAMarkOut) {
    const std::vector<NoteMove> moves(2);
    PitchMap fewer = handMap({5, 5});
    fewer.pitches.pop_back();
    expectRefused(fewer, moves);
    PitchMap more = handMap({5, 5});
    more.pitches.push_back(60.0f);
    expectRefused(more, moves);

    for (const auto& [first, end, secondFirst, secondEnd] :
         {std::array{1, 5, 5, 10}, std::array{0, 4, 5, 10}, std::array{0, 6, 5, 10}, std::array{0, 5, 5, 9},
          std::array{0, 5, 5, 11}, std::array{0, 10, 10, 10}, std::array{0, 0, 0, 10}}) {
        SCOPED_TRACE(testing::Message() << first << " " << end << " " << secondFirst << " " << secondEnd);
        PitchMap map = handMap({5, 5});
        map.notes[0].firstMark = static_cast<std::uint32_t>(first);
        map.notes[0].endMark = static_cast<std::uint32_t>(end);
        map.notes[1].firstMark = static_cast<std::uint32_t>(secondFirst);
        map.notes[1].endMark = static_cast<std::uint32_t>(secondEnd);
        expectRefused(map, moves);
    }
    PitchMap none = handMap({5, 5});
    none.notes.clear();
    expectRefused(none, {});
}

TEST(TunedSource, RefusesAMoveAbove12SemitonesAndAFlattenOutside0To1) {
    constexpr float kInfinity = std::numeric_limits<float>::infinity();
    constexpr float kNan = std::numeric_limits<float>::quiet_NaN();
    const PitchMap map = handMap({5, 5});
    for (const NoteMove move :
         {NoteMove{12.01f, 0.0f}, NoteMove{-12.01f, 0.0f}, NoteMove{kInfinity, 0.0f}, NoteMove{kNan, 0.0f},
          NoteMove{0.0f, -0.01f}, NoteMove{0.0f, 1.01f}, NoteMove{0.0f, kNan}, NoteMove{0.0f, kInfinity}}) {
        SCOPED_TRACE(testing::Message() << move.semitones << ", " << move.flatten);
        expectRefused(map, {{}, move});
    }
    EXPECT_NO_THROW(makeTuned(std::vector<float>(kLength), map, std::vector<NoteMove>{{12.0f, 1.0f}, {-12.0f, 0.0f}}));
}

// A map that no analysis makes must not hang or crash.
TEST(TunedSource, EndsWithPitchesThatNoAnalysisGives) {
    for (const float pitch : {-10000.0f, 10000.0f, std::numeric_limits<float>::quiet_NaN()}) {
        PitchMap map = handMap({11});
        map.pitches[3] = pitch;
        const std::vector<float> samples = pulses(map);
        EXPECT_EQ(tune(samples, map, std::array{NoteMove{1.0f, 1.0f}}).size(), kLength) << pitch;
    }
}

}  // namespace
