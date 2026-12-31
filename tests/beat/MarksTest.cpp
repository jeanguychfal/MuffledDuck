#include "muffledduck/beat/Lines.hpp"
#include "muffledduck/beat/Marks.hpp"
#include "muffledduck/beat/Match.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <numbers>
#include <random>
#include <stdexcept>
#include <utility>
#include <vector>

namespace muffledduck::beat {
namespace {

/// A steady beat found in a sound: `count` beats of `period` from `first`.
[[nodiscard]] Grid foundGrid(double first, double period, std::size_t count) {
    Grid grid;
    grid.first = first;
    grid.period = period;
    grid.strength = 1.0f;
    grid.steady = true;
    for (std::size_t i = 0; i < count; ++i) {
        grid.beats.push_back({first + period * static_cast<double>(i), static_cast<double>(i)});
    }
    return grid;
}

/// The beats of a player who speeds up all along, from 0.6 s apart to 0.48.
[[nodiscard]] Grid driftingGrid() {
    Grid grid;
    double time = 0.0;
    for (int i = 0; i < 60; ++i) {
        grid.beats.push_back({time, static_cast<double>(i)});
        time += 0.6 - 0.002 * i;
    }
    grid.first = 0.02;
    grid.period = 0.54;
    grid.strength = 1.0f;
    return grid;
}

[[nodiscard]] bool hasLineAt(const std::vector<double>& lines, double time) {
    return std::any_of(lines.begin(), lines.end(), [time](double line) { return std::fabs(line - time) < 1e-9; });
}

[[nodiscard]] std::vector<double> marksAt(double first, double period, const std::vector<int>& beats) {
    std::vector<double> marks;
    for (const int beat : beats) {
        marks.push_back(first + period * beat);
    }
    return marks;
}

[[nodiscard]] std::vector<double> countsOf(const Grid& grid) {
    std::vector<double> counts;
    for (const Beat& beat : grid.beats) {
        counts.push_back(beat.count);
    }
    return counts;
}

TEST(MarksTest, ASingleMarkWithoutAFoundBeatStandsAlone) {
    const std::vector<double> marks{3.0};

    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.6, 60.0);

    EXPECT_EQ(marked.grid.period, 0.0);
    ASSERT_EQ(marked.grid.beats.size(), 1u);
    EXPECT_EQ(marked.grid.beats[0].time, 3.0);
    EXPECT_FALSE(marked.next.has_value());
    EXPECT_TRUE(linesAcross(marked.grid, 60.0).empty());
}

TEST(MarksTest, ASingleMarkMovesTheFoundBeatOntoItself) {
    // Counts that do not start at 0, and a mark between two beats.
    Grid found = foundGrid(0.2, 0.5, 40);
    for (Beat& beat : found.beats) {
        beat.count += 2.0;
    }
    found.first -= 1.0;
    const std::vector<double> marks{3.45};  // nearest beats: 3.2 and 3.7

    const MarkedBeats marked = beatsOfMarks(marks, &found, 0.6, 20.0);

    EXPECT_EQ(marked.grid.period, 0.5);
    ASSERT_EQ(marked.grid.beats.size(), found.beats.size());
    EXPECT_EQ(marked.grid.beats.front().count, 0.0);
    EXPECT_NEAR(std::remainder(marks[0] - marked.grid.first, 0.5), 0.0, 1e-9);
    EXPECT_NEAR(marked.grid.first + 0.5 * marked.grid.beats[3].count, marked.grid.beats[3].time, 1e-9);
}

TEST(MarksTest, MarksEightBeatsApartSpaceAFoundBeatAndNearerOnesOnlyMoveIt) {
    const Grid found = foundGrid(0.0, 0.5, 100);

    const MarkedBeats far = beatsOfMarks(marksAt(0.1, 0.504, {2, 10}), &found, 0.6, 30.0);
    EXPECT_NEAR(far.grid.period, 0.504, 1e-9);
    EXPECT_EQ(countsOf(far.grid), (std::vector<double>{0, 8}));
    EXPECT_FALSE(far.unsure.has_value());

    const std::vector<double> marks{1.1, 4.63};  // 7 beats
    const MarkedBeats near = beatsOfMarks(marks, &found, 0.6, 30.0);
    EXPECT_EQ(near.grid.period, 0.5);
    EXPECT_EQ(countsOf(near.grid), (std::vector<double>{0, 7}));
    EXPECT_NEAR(near.grid.first, (marks[0] + marks[1] - 7 * 0.5) / 2, 1e-9);
    EXPECT_NEAR(near.apart, 0.015, 1e-9);
}

TEST(MarksTest, TheCountsFollowTheBeatsOfAPlayerWhoSpeedsUp) {
    const Grid found = driftingGrid();
    const std::vector<double> marks{found.beats[1].time, found.beats[50].time};

    const MarkedBeats marked = beatsOfMarks(marks, &found, 0.6, 60.0);

    EXPECT_EQ(countsOf(marked.grid), (std::vector<double>{0, 49}));
}

TEST(MarksTest, ASingleMarkMovesTheBeatsOfAPlayerWhoDriftsOntoItself) {
    const Grid found = driftingGrid();
    for (const std::size_t beat : {20u, 30u}) {
        for (const double off : {0.0, 0.05}) {
            const std::vector<double> marks{found.beats[beat].time + off};

            const MarkedBeats marked = beatsOfMarks(marks, &found, 0.6, 40.0);
            const std::vector<double> lines = linesAcross(marked.grid, 40.0);

            EXPECT_FALSE(marked.grid.steady);
            EXPECT_TRUE(hasLineAt(lines, marks[0])) << beat << " " << off;
            for (const Beat& each : found.beats) {
                EXPECT_TRUE(hasLineAt(lines, each.time + off)) << beat << " " << off << " " << each.count;
            }
            // And evenly on to both ends.
            EXPECT_LT(lines.front(), found.period);
            EXPECT_GT(lines.back(), 40.0 - found.period);
            EXPECT_NEAR(lines.back() - lines[lines.size() - 2], found.period, 1e-9);
        }
    }
}

TEST(MarksTest, TheLinesOfADriftingBeatThatStartsLateGoOnEvenlyBeforeItsFirst) {
    Grid found = driftingGrid();
    for (Beat& beat : found.beats) {
        beat.time += 2.0;
    }
    found.first += 2.0;

    const std::vector<double> lines = linesAcross(found, 40.0);

    // 2.0, the first beat, and 3 lines a period of 0.54 apart before it: 1.46, 0.92, 0.38.
    ASSERT_GT(lines.size(), 4u);
    for (std::size_t i = 0; i <= 3; ++i) {
        EXPECT_NEAR(lines[i], 2.0 - 0.54 * static_cast<double>(3 - i), 1e-9) << i;
    }
    EXPECT_NEAR(lines[4], found.beats[1].time, 1e-9);
}

TEST(MarksTest, ASlowBeatThatDriftsHasALineHalfwayBetweenEachTwoAlsoBeforeItsFirst) {
    Grid found;
    found.beats = {{3.0, 0.0}, {4.4, 1.0}, {5.9, 2.0}};
    found.first = 3.0;
    found.period = 1.45;
    found.strength = 1.0f;

    const std::vector<double> lines = linesAcross(found, 8.0);

    const std::vector<double> expected{0.1, 0.825, 1.55, 2.275, 3.0, 3.7, 4.4, 5.15, 5.9, 6.625, 7.35};
    ASSERT_EQ(lines.size(), expected.size());
    for (std::size_t i = 0; i < lines.size(); ++i) {
        EXPECT_NEAR(lines[i], expected[i], 1e-9) << i;
    }
}

TEST(MarksTest, ExactMarksGiveLinesWithinAMillisecondAndTheirBpm) {
    const std::vector<double> marks = marksAt(1.3, 0.48, {0, 1, 2, 3, 9, 25});

    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.6, 60.0);

    EXPECT_EQ(countsOf(marked.grid), (std::vector<double>{0, 1, 2, 3, 9, 25}));
    EXPECT_FALSE(marked.unsure.has_value());
    EXPECT_NEAR(marked.apart, 0.0, 1e-9);
    EXPECT_NEAR(marked.slowest, 125.0, 1e-6);
    EXPECT_NEAR(marked.fastest, 125.0, 1e-6);
    EXPECT_NEAR(linesPerMinute(marked.grid), 125.0, 1e-6);
    const std::vector<double> lines = linesAcross(marked.grid, 60.0);
    ASSERT_GT(lines.size(), 100u);
    EXPECT_LT(lines.front(), 0.48);
    EXPECT_GT(lines.back(), 60.0 - 0.48);
    for (std::size_t i = 0; i < lines.size(); ++i) {
        EXPECT_NEAR(std::remainder(lines[i] - 1.3, 0.48), 0.0, 0.001) << i;
    }
}

TEST(MarksTest, SeveralMarksGiveTheEvenSpacingNearestToAll) {
    const std::vector<double> marks{1.0, 1.52, 1.98, 2.5};

    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.6, 10.0);

    EXPECT_EQ(countsOf(marked.grid), (std::vector<double>{0, 1, 2, 3}));
    EXPECT_NEAR(marked.grid.period, 0.496, 1e-9);
    EXPECT_NEAR(marked.apart, 0.018, 1e-9);
    EXPECT_NEAR(marked.slowest, 60.0 / 0.52, 1e-9);
    EXPECT_NEAR(marked.fastest, 60.0 / 0.46, 1e-9);
}

TEST(MarksTest, TwoMarksAloneTakeTheCountNearestToTheLikelyPeriod) {
    const std::vector<double> marks{1.0, 5.0};

    EXPECT_EQ(countsOf(beatsOfMarks(marks, nullptr, 0.6, 30.0).grid), (std::vector<double>{0, 7}));
    EXPECT_EQ(countsOf(beatsOfMarks(marks, nullptr, 0.48, 30.0).grid), (std::vector<double>{0, 8}));
    EXPECT_EQ(countsOf(beatsOfMarks(marks, nullptr, 10.0, 30.0).grid), (std::vector<double>{0, 1}));
}

TEST(MarksTest, WithANeighborTheNearestTwoMarksAreSeveralBeats) {
    // 3, 5, 4 and 6 beats apart. The section beside is 6% slower or faster.
    const std::vector<double> marks = marksAt(1.0, 0.5, {0, 3, 8, 12, 18});

    for (const double likely : {0.53, 0.47}) {
        const MarkedBeats marked = beatsOfMarks(marks, nullptr, likely, 60.0, true);

        EXPECT_EQ(countsOf(marked.grid), (std::vector<double>{0, 3, 8, 12, 18})) << likely;
        EXPECT_FALSE(marked.unsure.has_value()) << likely;
    }
}

TEST(MarksTest, WithANeighborTheNearestTwoMarksNeedNotBeTheFirstTwo) {
    // 6, 4 and 3 beats apart: the last two are the nearest.
    const std::vector<double> marks{1.0, 4.0, 6.0, 7.5};

    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.53, 30.0, true);

    EXPECT_EQ(countsOf(marked.grid), (std::vector<double>{0, 6, 10, 13}));
}

TEST(MarksTest, TheCountByANeighborIsSureOnlyUpToFourBeats) {
    for (const double likely : {0.53, 0.47}) {
        for (const int apart : {4, 5, 16}) {
            const std::vector<double> marks = marksAt(1.0, 0.5, {0, apart});

            const MarkedBeats marked = beatsOfMarks(marks, nullptr, likely, 60.0, true);

            EXPECT_EQ(marked.unsure.has_value(), apart > 4) << apart << " " << likely;
            if (apart < 16) {
                EXPECT_EQ(countsOf(marked.grid), (std::vector<double>{0, static_cast<double>(apart)})) << likely;
            }
        }
    }
    // The doubt stays when more marks are counted from there.
    const std::vector<double> marks = marksAt(1.0, 0.5, {0, 16, 32});
    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.5, 60.0, true);
    ASSERT_TRUE(marked.unsure.has_value());
    EXPECT_NEAR(*marked.unsure, 0.5 * (marks[0] + marks[1]), 1e-9);
}

TEST(MarksTest, ASlowBeatHasALineHalfwayAndTwiceTheBpm) {
    const std::vector<double> marks{1.0, 2.5, 4.0};

    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.6, 10.0);

    EXPECT_NEAR(marked.slowest, 80.0, 1e-9);
    EXPECT_NEAR(marked.fastest, 80.0, 1e-9);
    const std::vector<double> lines = linesAcross(marked.grid, 10.0);
    ASSERT_EQ(lines.size(), 14u);
    EXPECT_NEAR(lines[0], 0.25, 1e-9);
    EXPECT_NEAR(lines[1], 1.0, 1e-9);
}

TEST(MarksTest, TheNextPlaceIsTwiceAsFarAsWhatIsCountedThenBeforeTheFirstMarkThenNowhere) {
    const std::vector<double> marks = marksAt(10.0, 0.5, {0, 1, 2, 3});

    EXPECT_NEAR(*beatsOfMarks(marks, nullptr, 0.6, 30.0).next, 14.5, 1e-9);
    EXPECT_NEAR(*beatsOfMarks(marksAt(10.0, 0.5, {0, 1, 2, 3, 9, 20}), nullptr, 0.6, 60.0).next, 28.0, 1e-9);
    EXPECT_NEAR(*beatsOfMarks(marks, nullptr, 0.6, 14.0).next, 7.0, 1e-9);
    EXPECT_FALSE(beatsOfMarks(marksAt(2.0, 0.5, {0, 1, 2, 3}), nullptr, 0.6, 5.0).next.has_value());
}

TEST(MarksTest, AGapThatCannotBeCountedIsNamed) {
    const std::vector<double> marks = marksAt(1.0, 0.5, {0, 1, 2, 3, 73});

    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.6, 60.0);

    ASSERT_TRUE(marked.unsure.has_value());
    EXPECT_NEAR(*marked.unsure, 0.5 * (marks[3] + marks[4]), 1e-9);
    EXPECT_EQ(marked.grid.beats.back().count, 73.0);
}

TEST(MarksTest, OfSeveralDoubtfulGapsTheEarliestIsNamed) {
    // Counted first is the shorter one, after the marks that are close together.
    const std::vector<double> marks = marksAt(1.0, 0.5, {0, 73, 74, 75, 76, 136});

    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.6, 80.0);

    EXPECT_NEAR(*marked.unsure, 0.5 * (marks[0] + marks[1]), 1e-9);
}

TEST(MarksTest, AMarkThatComesAlmostWithTheOneBeforeIsLeftOut) {
    const std::vector<double> marks{1.0, 1.5, 1.99999, 2.0, 2.14, 2.5};

    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.6, 120.0);

    EXPECT_EQ(countsOf(marked.grid), (std::vector<double>{0, 1, 2, 3}));
    EXPECT_NEAR(marked.grid.period, 0.5, 1e-4);
    const std::vector<double> cut{1.99999, 2.0};
    EXPECT_EQ(beatsOfMarks(cut, nullptr, 0.6, 120.0).grid.period, 0.0);
}

TEST(MarksTest, TwoMarksOnOneFoundBeatStillHaveANextPlace) {
    const Grid found = foundGrid(0.0, 0.5, 100);
    const std::vector<double> marks{2.0, 2.2};

    const MarkedBeats marked = beatsOfMarks(marks, &found, 0.6, 30.0);

    EXPECT_EQ(countsOf(marked.grid), (std::vector<double>{0, 0}));
    ASSERT_TRUE(marked.next.has_value());
    EXPECT_NEAR(*marked.next, 3.2, 1e-9);
}

TEST(MarksTest, BadMarksAndALikelyPeriodOfNothingAreRefused) {
    const std::vector<double> none;
    const std::vector<double> twice{1.0, 1.0};
    const std::vector<double> back{2.0, 1.0};
    const std::vector<double> good{1.0, 2.0};

    EXPECT_THROW(static_cast<void>(beatsOfMarks(none, nullptr, 0.6, 10.0)), std::invalid_argument);
    EXPECT_THROW(static_cast<void>(beatsOfMarks(twice, nullptr, 0.6, 10.0)), std::invalid_argument);
    EXPECT_THROW(static_cast<void>(beatsOfMarks(back, nullptr, 0.6, 10.0)), std::invalid_argument);
    EXPECT_THROW(static_cast<void>(beatsOfMarks(good, nullptr, 0.0, 10.0)), std::invalid_argument);
}

// ---- Players who waver ----

/// The same numbers with every standard library: its distributions are not the same, its generator is.
class Random {
public:
    explicit Random(std::uint32_t seed) : m_generator(seed) {}

    [[nodiscard]] double uniform(double from, double to) {
        return from + (to - from) * (static_cast<double>(m_generator()) / 4294967296.0);
    }

    [[nodiscard]] double normal() {
        const double radius = std::sqrt(-2.0 * std::log(1.0 - uniform(0.0, 1.0)));
        return radius * std::cos(2.0 * std::numbers::pi * uniform(0.0, 1.0));
    }

private:
    std::mt19937 m_generator;
};

/// The beats of 110 s of a player whose tempo wanders by about `waver`.
[[nodiscard]] std::vector<double> played(Random& random, double period, double waver) {
    const double phase = random.uniform(0.0, 2.0 * std::numbers::pi);
    const double length = random.uniform(12.0, 30.0);
    double drift = 0.0;
    std::vector<double> beats{1.0};
    for (int i = 0; beats.back() < 111.0; ++i) {
        drift = 0.8 * drift + 0.5 * waver * 0.6 * random.normal();
        const double speed = 1.0 + 0.7 * waver * std::sin(phase + 2.0 * std::numbers::pi * i / length) + drift;
        beats.push_back(beats.back() + period / speed);
    }
    return beats;
}

/// The beat nearest to `time`.
[[nodiscard]] std::size_t beatAt(const std::vector<double>& beats, double time) {
    const auto after = std::lower_bound(beats.begin(), beats.end(), time);
    const std::size_t at = std::min(static_cast<std::size_t>(after - beats.begin()), beats.size() - 1);
    return at > 0 && time - beats[at - 1] < beats[at] - time ? at - 1 : at;
}

/// AC16. A sure count is wrong for about one player in 2000 (seed 0 is one), as ADR 0022 measured: fixed seeds.
TEST(MarksTest, WithMarksWhereTheAppSaysNoSureCountIsWrong) {
    int sure = 0;
    for (std::uint32_t seed = 1; seed <= 100; ++seed) {
        Random random(seed);
        const std::vector<double> beats = played(random, 60.0 / random.uniform(75.0, 150.0), 0.02);
        const auto tap = [&random, &beats](std::size_t beat) { return beats[beat] + random.uniform(-0.03, 0.03); };
        std::vector<std::size_t> marked{0, 1, 2, 3};
        std::vector<double> marks{tap(0), tap(1), tap(2), tap(3)};
        bool alwaysSure = true;
        for (int more = 0; more < 40; ++more) {
            const MarkedBeats result = beatsOfMarks(marks, nullptr, 0.6, beats.back() + 0.5);
            alwaysSure = alwaysSure && !result.unsure.has_value();
            for (std::size_t i = 0; i < marks.size(); ++i) {
                if (result.unsure.has_value() && marks[i] > *result.unsure) {
                    break;
                }
                ASSERT_EQ(result.grid.beats[i].count,
                          static_cast<double>(marked[i]) - static_cast<double>(marked.front()))
                    << "seed " << seed << ", mark " << i << " of " << marks.size();
            }
            if (!result.next.has_value()) {
                break;
            }
            const std::size_t beat = beatAt(beats, *result.next);
            const auto place = std::lower_bound(marked.begin(), marked.end(), beat);
            if (place != marked.end() && *place == beat) {
                break;
            }
            marks.insert(marks.begin() + (place - marked.begin()), tap(beat));
            marked.insert(place, beat);
        }
        EXPECT_GT(marks.back() - marks.front(), 90.0) << "seed " << seed;
        sure += alwaysSure ? 1 : 0;
    }
    // Each of some 13 gaps is sure 96 times in 100.
    EXPECT_GE(sure, 50);
}

/// AC16.
TEST(MarksTest, AMarkSeventyBeatsFurtherIsCountedRightOrNotSure) {
    int unsure = 0;
    for (std::uint32_t seed = 0; seed < 100; ++seed) {
        Random random(seed);
        const std::vector<double> beats = played(random, 60.0 / random.uniform(75.0, 150.0), 0.02);
        std::vector<double> marks;
        for (const std::size_t beat : {0u, 1u, 2u, 3u, 73u}) {
            marks.push_back(beats[beat] + random.uniform(-0.03, 0.03));
        }

        const MarkedBeats result = beatsOfMarks(marks, nullptr, 0.6, 120.0);

        if (result.unsure.has_value()) {
            ++unsure;
        } else {
            EXPECT_EQ(result.grid.beats.back().count, 73.0) << "seed " << seed;
        }
    }
    EXPECT_GT(unsure, 50);
}

// ---- Match with the grid of two marks ----

TEST(MarksTest, MatchPutsTwoMarksOnTheBeatsOfAReference) {
    const Beats reference{{foundGrid(0.0, 0.5, 200)}};
    // Up to 15% apart, and about half and double.
    for (const double period : {0.435, 0.47, 0.5, 0.55, 0.575, 0.235, 0.27, 0.95, 1.1}) {
        const std::vector<double> marks = marksAt(1.2, period, {0, 16});
        const Beats track{{beatsOfMarks(marks, nullptr, period, 30.0).grid}};
        const double start = 2.0 - 1.2 + 0.04;  // the first mark about on a line

        const std::optional<Matched> matched = match({reference, 10000, 0.0}, {track, 10000, start});

        ASSERT_TRUE(matched.has_value()) << period;
        for (const double mark : marks) {
            const double heard = matched->start + mark * 10000.0 / matched->tempo;
            EXPECT_LT(std::fabs(std::remainder(heard, 0.5)), 0.02) << period;
        }
    }
}

TEST(MarksTest, MatchTakesTheGridOfTheMarksOfAReference) {
    const Beats reference{{beatsOfMarks(marksAt(0.3, 0.5, {0, 16}), nullptr, 0.5, 60.0).grid}};
    const Beats track{{foundGrid(0.2, 0.46, 60)}};

    const std::optional<Matched> matched = match({reference, 10000, 0.0}, {track, 10000, 0.15});

    ASSERT_TRUE(matched.has_value());
    for (const Beat& beat : track.grids[0].beats) {
        const double heard = matched->start + beat.time * 10000.0 / matched->tempo;
        EXPECT_LT(std::fabs(std::remainder(heard - 0.3, 0.5)), 0.02) << beat.count;
    }
}

/// The known beats at these counts, from 0, are at these times.
void expectKnown(const MarkedBeats& marked, const std::vector<std::pair<double, double>>& beats) {
    EXPECT_FALSE(marked.known.steady);
    EXPECT_EQ(marked.known.period, marked.grid.period);
    for (const auto& [count, time] : beats) {
        const auto found = std::find_if(marked.known.beats.begin(), marked.known.beats.end(),
                                        [wanted = count](const Beat& beat) { return beat.count == wanted; });
        ASSERT_NE(found, marked.known.beats.end()) << count;
        EXPECT_NEAR(found->time, time, 0.001) << count;
    }
    for (std::size_t i = 1; i < marked.known.beats.size(); ++i) {
        EXPECT_GT(marked.known.beats[i].count, marked.known.beats[i - 1].count);
        EXPECT_GT(marked.known.beats[i].time, marked.known.beats[i - 1].time);
    }
}

TEST(MarksTest, WithoutAFoundBeatTheKnownBeatsAreTheMarks) {
    const std::vector<double> marks{1.0, 1.52, 2.0, 4.01};
    const MarkedBeats marked = beatsOfMarks(marks, nullptr, 0.5, 30.0);

    EXPECT_EQ(marked.known.beats.size(), marks.size());
    expectKnown(marked, {{0, 1.0}, {1, 1.52}, {2, 2.0}, {6, 4.01}});
    EXPECT_EQ(beatsOfMarks(std::vector<double>{1.0}, nullptr, 0.5, 30.0).known.beats.size(), 1u);
}

TEST(MarksTest, AMarkReplacesTheFoundBeatOfItsCountAndTheOthersStay) {
    Grid found = foundGrid(1.0, 0.5, 40);
    found.beats[10].time = 6.12;  // wrong
    found.steady = false;
    const std::vector<double> marks{6.0, 8.03};

    const MarkedBeats marked = beatsOfMarks(marks, &found, 0.5, 30.0);

    EXPECT_EQ(marked.known.beats.size(), 40u);
    expectKnown(marked, {{-10, 1.0}, {0, 6.0}, {1, 6.5}, {4, 8.03}, {29, 20.5}});
    // One mark alone does the same, and a steady beat has a beat at each count of its line.
    found.beats[10].time = 6.0;
    found.beats.erase(found.beats.begin() + 20);
    found.steady = true;
    const MarkedBeats one = beatsOfMarks(std::vector<double>{6.03}, &found, 0.5, 30.0);
    EXPECT_EQ(one.known.beats.size(), 40u);
    expectKnown(one, {{9, 5.5}, {10, 6.03}, {11, 6.5}, {20, 11.0}});
}

TEST(MarksTest, MarksFarFromTheFoundBeatsMoveThemAllAndMarksThatDisagreeCountAlone) {
    const Grid found = foundGrid(1.0, 0.5, 40);
    // All 0.2 s later: the user counts the offbeat.
    const MarkedBeats off = beatsOfMarks(std::vector<double>{3.2, 5.21, 7.19}, &found, 0.5, 30.0);
    EXPECT_EQ(off.known.beats.size(), 40u);
    expectKnown(off, {{-4, 1.2}, {0, 3.2}, {1, 3.7}, {4, 5.21}, {8, 7.19}});

    const MarkedBeats alone = beatsOfMarks(std::vector<double>{3.1, 4.85, 7.0}, &found, 0.5, 30.0);
    EXPECT_EQ(alone.known.beats.size(), 3u);
}

/// Marks every 8 beats, `off` seconds from the found beats of a player and up to `tapping` more: all beats are known,
/// each moved as the marks are, and a track that sounds as the found beats do is not bent.
void expectMarksOffTheBeat(double off, double tapping, double waver, unsigned seed) {
    std::mt19937 random(seed);
    std::uniform_real_distribution<double> any(-1.0, 1.0);
    std::vector<double> times{1.0};
    while (times.size() < 60) {
        times.push_back(times.back() + 0.5 * (1.0 + waver * any(random)));
    }
    Grid found = foundGrid(1.0, 0.5, times.size());
    found.steady = waver == 0.0;
    for (std::size_t i = 0; i < times.size(); ++i) {
        found.beats[i].time = times[i];
    }
    std::vector<double> marks;
    for (std::size_t i = 2; i < times.size(); i += 8) {
        marks.push_back(times[i] + off + tapping * any(random));
    }

    const MarkedBeats marked = beatsOfMarks(marks, &found, 0.5, 32.0);

    const std::vector<Beat>& known = marked.known.beats;
    ASSERT_GE(known.size(), times.size() - 1) << off << " " << seed;
    std::size_t mark = 0;
    for (std::size_t i = 0; i < known.size(); ++i) {
        if (i > 0) {
            ASSERT_EQ(known[i].count, known[i - 1].count + 1.0) << off << " " << seed;
        }
        if (mark < marks.size() && known[i].time == marks[mark]) {
            EXPECT_EQ(known[i].count, 8.0 * static_cast<double>(mark)) << off << " " << seed;
            ++mark;
        } else {
            double apart = std::numeric_limits<double>::infinity();
            for (const double time : times) {
                apart = std::min(apart, std::fabs(std::remainder(known[i].time - time - off, 0.5)));
            }
            EXPECT_LT(apart, tapping + 0.5 * waver + 0.001) << off << " " << seed << " " << i;
        }
    }
    EXPECT_EQ(mark, marks.size()) << off << " " << seed;
    const Beats theirs{{found}};
    const Beats ours{{marked.known}};
    const std::optional<LineMatch> match = matchLines({theirs, 10000, 3.0}, {ours, 10000, 3.0}, marks, true);
    ASSERT_TRUE(match.has_value()) << off << " " << seed;
    // A tap is trusted: the track is bent by as much as the taps differ, and no more.
    EXPECT_LE(match->most, 0.001 + tapping / 2.0 + waver) << off << " " << seed;
}

TEST(MarksTest, MarksOnTheOffbeatCountAllOnTheSameSide) {
    for (const double off : {0.2, 0.235, 0.25, 0.265, 0.3, -0.2, -0.25, -0.3}) {
        for (unsigned seed = 0; seed < 5; ++seed) {
            expectMarksOffTheBeat(off, 0.0, 0.0, seed);
            expectMarksOffTheBeat(off, 0.025, 0.0, seed);
            expectMarksOffTheBeat(off, 0.025, 0.03, seed);
        }
    }
}

TEST(MarksTest, MarksSomeOnTheBeatAndSomeOnTheOffbeatCountAlone) {
    const Grid found = foundGrid(1.0, 0.5, 60);
    for (const double off : {0.235, 0.25, 0.265, -0.25}) {
        const std::vector<double> marks{2.0, 6.0 + off, 10.0, 14.0 + off, 18.0};

        const MarkedBeats marked = beatsOfMarks(marks, &found, 0.5, 32.0);

        ASSERT_EQ(marked.known.beats.size(), marks.size()) << off;
        for (std::size_t i = 0; i < marks.size(); ++i) {
            EXPECT_EQ(marked.known.beats[i].count, marked.grid.beats[i].count) << off;
        }
    }
}

}  // namespace
}  // namespace muffledduck::beat
