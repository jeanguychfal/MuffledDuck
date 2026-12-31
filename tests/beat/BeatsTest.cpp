#include "muffledduck/beat/Beats.hpp"
#include "muffledduck/beat/Rises.hpp"

#include "muffledduck/dsp/SignalGenerator.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <numbers>
#include <random>
#include <utility>
#include <vector>

namespace muffledduck::beat {
namespace {

constexpr std::uint32_t kRate = 8000;

class Memory final : public core::ISampleSource {
public:
    explicit Memory(std::vector<float> samples) : m_samples(std::move(samples)) {}
    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }
    void read(std::uint64_t first, std::span<float> out) override {
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

private:
    std::vector<float> m_samples;
};

[[nodiscard]] Beats beatsOfSound(std::vector<float> samples) {
    Memory sound(std::move(samples));
    Rises rises(sound, kRate);
    while (!rises.step()) {
    }
    return findBeats(rises.values());
}

[[nodiscard]] std::vector<float> silence(double seconds) {
    return std::vector<float>(static_cast<std::size_t>(seconds * kRate), 0.0f);
}

/// Adds `spec` from `at` on, for `seconds`.
void add(std::vector<float>& sound, double at, double seconds, const dsp::SignalSpec& spec) {
    const std::size_t first = static_cast<std::size_t>(at * kRate);
    if (first >= sound.size()) {
        return;
    }
    const std::size_t count = std::min(static_cast<std::size_t>(seconds * kRate), sound.size() - first);
    const std::vector<float> hit = dsp::generateSignal(spec, kRate, count);
    for (std::size_t i = 0; i < count; ++i) {
        sound[first + i] += hit[i];
    }
}

void click(std::vector<float>& sound, double at, std::uint32_t seed = 1) {
    dsp::SignalSpec spec = dsp::SignalSpec::noise(0.5f, seed);
    spec.decaySeconds = 0.01;
    add(sound, at, 0.08, spec);
}

[[nodiscard]] std::vector<float> clicks(double seconds, double first, double period) {
    std::vector<float> sound = silence(seconds);
    std::uint32_t seed = 1;
    for (double at = first; at < seconds - 0.1; at += period) {
        click(sound, at, seed++);
    }
    return sound;
}

/// Rises made without sound: a pulse of 10 at each beat.
[[nodiscard]] std::vector<float> pulses(double seconds, const std::vector<double>& times) {
    std::vector<float> rises(static_cast<std::size_t>(seconds * kRisesPerSecond), 0.0f);
    for (const double time : times) {
        rises.at(static_cast<std::size_t>(std::llround(time * kRisesPerSecond))) = 10.0f;
    }
    return rises;
}

[[nodiscard]] std::vector<double> regular(std::size_t count, double first, double period) {
    std::vector<double> times;
    for (std::size_t i = 0; i < count; ++i) {
        times.push_back(first + period * static_cast<double>(i));
    }
    return times;
}

TEST(BeatsTest, FindsTempiFrom60To180) {
    for (const double bpm : {60.0, 72.5, 90.0, 100.4, 117.0, 120.0, 133.7, 150.0, 166.0, 180.0}) {
        const double period = 60.0 / bpm;
        const Beats beats = beatsOfSound(clicks(60.0, 0.2, period));

        ASSERT_FALSE(beats.grids.empty()) << bpm;
        const Grid& grid = beats.grids.front();
        // Half or double is the same beat.
        const double counted = grid.period / std::exp2(std::round(std::log2(grid.period / period)));
        EXPECT_NEAR(counted / period, 1.0, 0.0003) << bpm;
        EXPECT_TRUE(grid.steady) << bpm;
        EXPECT_GE(grid.strength, 0.16f) << bpm;
        // The line is on the clicks: a click counts from a little before it, where its rise begins.
        const double offset = grid.first - 0.2 - period * std::round((grid.first - 0.2) / period);
        EXPECT_NEAR(offset, 0.0, 0.015) << bpm;
        for (std::size_t i = 1; i < beats.grids.size(); ++i) {
            EXPECT_LE(beats.grids[i].strength, beats.grids[i - 1].strength) << bpm;
        }
        ASSERT_GE(grid.beats.size(), 8u);
        for (std::size_t i = 1; i < grid.beats.size(); ++i) {
            ASSERT_GT(grid.beats[i].time, grid.beats[i - 1].time);
            ASSERT_GT(grid.beats[i].count, grid.beats[i - 1].count);
        }
    }
}

TEST(BeatsTest, EightBeatsAreFoundAndSevenAreNot) {
    for (const double period : {0.4, 0.5, 0.75}) {
        EXPECT_TRUE(findBeats(pulses(12.0, regular(7, 0.5, period))).grids.empty()) << period;

        const Beats eight = findBeats(pulses(12.0, regular(8, 0.5, period)));
        ASSERT_FALSE(eight.grids.empty()) << period;
        EXPECT_NEAR(eight.grids.front().period, period, 0.002) << period;
        EXPECT_EQ(eight.grids.front().beats.size(), 8u) << period;
    }
}

// Ten clear beats, but with too long a silence between them they are under half of the beats of the path.
TEST(BeatsTest, ClearBeatsMustBeHalfOfThoseTheyAreAmong) {
    const auto twoGroups = [](int missing) {
        std::vector<double> times = regular(5, 0.5, 0.5);
        for (const double time : regular(5, 0.5 + (5 + missing) * 0.5, 0.5)) {
            times.push_back(time);
        }
        return pulses(times.back() + 1.0, times);
    };

    EXPECT_FALSE(findBeats(twoGroups(6)).grids.empty());
    EXPECT_TRUE(findBeats(twoGroups(14)).grids.empty());
}

// A strum: the sound rises before its loudest moment, and the beat is where the rise begins, 50 ms before it at most.
TEST(BeatsTest, ABeatIsWhereItsRisePassesAQuarter) {
    for (const int before : {0, 6, 14}) {
        std::vector<float> rises = pulses(16.0, regular(24, 1.0, 0.5));
        for (const double time : regular(24, 1.0, 0.5)) {
            const std::size_t peak = static_cast<std::size_t>(std::llround(time * kRisesPerSecond));
            for (int i = 1; i <= before; ++i) {
                rises[peak - static_cast<std::size_t>(i)] = 3.0f;
            }
        }

        const Beats beats = findBeats(rises);

        ASSERT_FALSE(beats.grids.empty()) << before;
        const double early = 1.0 - beats.grids.front().beats.front().time;
        const double expected = std::min(before / 200.0, 0.05);
        EXPECT_GE(early, expected) << before;
        EXPECT_LE(early, expected + 0.015) << before;
    }
}

TEST(BeatsTest, NothingGivesNoBeat) {
    EXPECT_TRUE(findBeats({}).grids.empty());
    EXPECT_TRUE(findBeats(std::vector<float>(30, 5.0f)).grids.empty());
    EXPECT_TRUE(findBeats(std::vector<float>(4000, 0.0f)).grids.empty());
    EXPECT_TRUE(beatsOfSound(silence(30.0)).grids.empty());
}

TEST(BeatsTest, NoiseHasNoBeat) {
    for (std::uint32_t seed = 1; seed <= 100; ++seed) {
        const float level = seed % 2 == 0 ? 0.5f : 0.003f;
        std::vector<float> sound = silence(8.0);
        add(sound, 0.0, 8.0, dsp::SignalSpec::noise(level, seed));

        EXPECT_TRUE(beatsOfSound(std::move(sound)).grids.empty()) << seed;
    }
}

TEST(BeatsTest, AHeldNoteHasNoBeat) {
    for (std::uint32_t seed = 1; seed <= 100; ++seed) {
        std::mt19937 random(seed);
        std::uniform_real_distribution<double> frequency(60.0, 900.0);
        dsp::SignalSpec spec =
            seed % 2 == 0 ? dsp::SignalSpec::saxLike(frequency(random)) : dsp::SignalSpec::sine(frequency(random));
        std::vector<float> sound = silence(8.0);
        add(sound, 0.3, 7.5, spec);

        EXPECT_TRUE(beatsOfSound(std::move(sound)).grids.empty()) << seed << " " << spec.frequencyHz;
    }
}

TEST(BeatsTest, ClicksAtRandomTimesHaveNoBeat) {
    for (std::uint32_t seed = 1; seed <= 100; ++seed) {
        std::mt19937 random(seed);
        std::uniform_real_distribution<double> gap(0.1, 1.5);
        std::vector<float> sound = silence(15.0);
        for (double at = gap(random); at < 14.5; at += gap(random)) {
            click(sound, at, seed);
        }

        EXPECT_TRUE(beatsOfSound(std::move(sound)).grids.empty()) << seed;
    }
}

TEST(BeatsTest, FewClicksHaveNoBeat) {
    for (int count = 2; count <= 7; ++count) {
        std::vector<float> sound = silence(20.0);
        for (int i = 0; i < count; ++i) {
            click(sound, 1.0 + 0.5 * i);
        }
        EXPECT_TRUE(beatsOfSound(std::move(sound)).grids.empty()) << count;
    }
}

TEST(BeatsTest, NotesAndChordsAtRandomTimesHaveNoBeat) {
    for (std::uint32_t seed = 1; seed <= 100; ++seed) {
        std::mt19937 random(seed);
        std::uniform_real_distribution<double> gap(0.1, 1.5);
        std::uniform_real_distribution<double> frequency(80.0, 700.0);
        std::vector<float> sound = silence(15.0);
        for (double at = gap(random); at < 14.0; at += gap(random)) {
            const double root = frequency(random);
            const bool chord = seed % 2 == 0;
            for (const double ratio : {1.0, 1.26, 1.5}) {
                dsp::SignalSpec spec = dsp::SignalSpec::guitarLike(root * ratio);
                spec.amplitude = 0.25f;
                add(sound, at, 1.0, spec);
                if (!chord) {
                    break;
                }
            }
        }

        EXPECT_TRUE(beatsOfSound(std::move(sound)).grids.empty()) << seed;
    }
}

TEST(BeatsTest, ASteadyLineCountsThroughAPause) {
    std::vector<double> times = regular(20, 0.5, 0.5);
    for (const double time : regular(20, 0.5 + 24 * 0.5, 0.5)) {
        times.push_back(time);
    }

    const Beats beats = findBeats(pulses(23.0, times));

    ASSERT_FALSE(beats.grids.empty());
    const Grid& grid = beats.grids.front();
    ASSERT_TRUE(grid.steady);
    ASSERT_EQ(grid.beats.size(), 40u);
    EXPECT_EQ(grid.beats.front().count, 0.0);
    EXPECT_EQ(grid.beats.back().count, 43.0);
    EXPECT_NEAR(grid.first, 0.5, 0.012);
    const std::vector<double> lines = linesOf(grid);
    ASSERT_EQ(lines.size(), 44u);
    for (std::size_t i = 0; i < lines.size(); ++i) {
        EXPECT_NEAR(lines[i], 0.5 + 0.5 * static_cast<double>(i), 0.012) << i;
    }
}

TEST(BeatsTest, ADriftingPlayerIsNotSteady) {
    std::vector<double> times;
    double at = 0.5;
    for (int i = 0; i < 100; ++i) {
        times.push_back(at);
        at += 0.5 * (1.03 - 0.0006 * i);
    }

    const Beats beats = findBeats(pulses(at + 1.0, times));

    ASSERT_FALSE(beats.grids.empty());
    const Grid& grid = beats.grids.front();
    EXPECT_FALSE(grid.steady);
    ASSERT_EQ(grid.beats.size(), times.size());
    for (std::size_t i = 0; i < times.size(); ++i) {
        // A beat counts from where its rise begins: a little early.
        EXPECT_NEAR(grid.beats[i].time, times[i], 0.012) << i;
        EXPECT_EQ(grid.beats[i].count, static_cast<double>(i)) << i;
    }
}

TEST(BeatsTest, SaysHowStrongItIsBetweenTheBeats) {
    const Beats alone = findBeats(pulses(30.0, regular(40, 0.5, 0.6)));
    ASSERT_FALSE(alone.grids.empty());
    EXPECT_LT(alone.grids.front().between, 0.1f);

    // As strong halfway: hits twice as often as a comfortable beat.
    const Beats doubled = findBeats(pulses(30.0, regular(96, 0.5, 0.3)));
    ASSERT_FALSE(doubled.grids.empty());
    const auto twice = std::find_if(doubled.grids.begin(), doubled.grids.end(),
                                    [](const Grid& grid) { return std::fabs(grid.period - 0.6) < 0.01; });
    ASSERT_NE(twice, doubled.grids.end());
    EXPECT_GT(twice->between, 0.9f);
}

[[nodiscard]] Grid gridOf(double first, double period, bool steady, const std::vector<Beat>& beats) {
    Grid grid;
    grid.first = first;
    grid.period = period;
    grid.steady = steady;
    grid.beats = beats;
    return grid;
}

TEST(BeatsTest, TheLinesOfASteadyGridAreItsLine) {
    // The beats are a little off their line, and the one of count 2 is lost.
    const Grid grid = gridOf(1.0, 0.5, true, {{1.51, 1.0}, {2.49, 3.0}});

    const std::vector<double> lines = linesOf(grid);

    ASSERT_EQ(lines.size(), 3u);
    EXPECT_DOUBLE_EQ(lines[0], 1.5);
    EXPECT_DOUBLE_EQ(lines[1], 2.0);
    EXPECT_DOUBLE_EQ(lines[2], 2.5);
    EXPECT_DOUBLE_EQ(linesPerMinute(grid), 120.0);
}

TEST(BeatsTest, TheLinesOfAnUnsteadyGridAreItsBeatsAndTheLostOnes) {
    const Grid grid = gridOf(1.0, 0.5, false, {{1.0, 0.0}, {1.52, 1.0}, {2.72, 3.0}, {3.3, 4.0}});

    const std::vector<double> lines = linesOf(grid);

    ASSERT_EQ(lines.size(), 5u);
    EXPECT_DOUBLE_EQ(lines[0], 1.0);
    EXPECT_DOUBLE_EQ(lines[1], 1.52);
    EXPECT_DOUBLE_EQ(lines[2], 2.12);
    EXPECT_DOUBLE_EQ(lines[3], 2.72);
    EXPECT_DOUBLE_EQ(lines[4], 3.3);
}

TEST(BeatsTest, ASlowBeatGetsALineHalfwayToo) {
    const Grid grid = gridOf(1.0, 1.25, true, {{1.0, 0.0}, {3.5, 2.0}});

    const std::vector<double> lines = linesOf(grid);

    ASSERT_EQ(lines.size(), 5u);
    for (std::size_t i = 0; i < lines.size(); ++i) {
        EXPECT_DOUBLE_EQ(lines[i], 1.0 + 0.625 * static_cast<double>(i));
    }
    EXPECT_DOUBLE_EQ(linesPerMinute(grid), 96.0);
}

TEST(BeatsTest, AGridWithoutBeatsHasNoLines) {
    EXPECT_TRUE(linesOf(Grid{}).empty());
    EXPECT_EQ(linesPerMinute(Grid{}), 0.0);
}

// At the tightness of 400 that there was, the count of this player slips (ADR 0024).
TEST(BeatsTest, TheCountOfAPlayerWhoWaversDoesNotSlip) {
    std::vector<double> times;
    double at = 0.5;
    for (int i = 0; i < 100; ++i) {
        times.push_back(at);
        at += 0.5 * (1.0 + 0.06 * std::sin(2.0 * std::numbers::pi * i / 32.0));
    }

    const Beats beats = findBeats(pulses(at + 1.0, times));

    ASSERT_FALSE(beats.grids.empty());
    const Grid& grid = beats.grids.front();
    ASSERT_EQ(grid.beats.size(), times.size());
    for (std::size_t i = 0; i < times.size(); ++i) {
        EXPECT_EQ(grid.beats[i].count, static_cast<double>(i)) << i;
        EXPECT_NEAR(grid.beats[i].time, times[i], 0.012) << i;
    }
}

}  // namespace
}  // namespace muffledduck::beat
