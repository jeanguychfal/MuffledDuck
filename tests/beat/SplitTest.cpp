#include "muffledduck/beat/Split.hpp"

#include <gtest/gtest.h>

#include <cstddef>
#include <optional>
#include <random>
#include <vector>

namespace muffledduck::beat {
namespace {

constexpr double kBeat = 0.5;     ///< Seconds, before the change.
constexpr double kTapOff = 0.03;  ///< Seconds: a tap is off by so much at most.
constexpr std::size_t kTracks = 100;

/// A mark on every fourth beat of a steady player, `seconds` at one tempo and then as long at one `percent` slower.
struct Tapped {
    std::vector<Beat> marks;
    std::size_t change = 0;  ///< The mark on the last beat of the first tempo.
};

[[nodiscard]] Tapped tapped(double percent, double seconds, double tapOff, std::mt19937& random) {
    std::uniform_real_distribution<double> off(-1.0, 1.0);
    Tapped result;
    double time = 1.0;
    double count = 0.0;
    for (double part = 0.0; part < 2.0; part += 1.0) {
        const double period = kBeat * (1.0 + part * percent / 100.0);
        const double end = time + seconds;
        while (time < end) {
            result.marks.push_back({time + tapOff * off(random), count});
            time += 4.0 * period;
            count += 4.0;
        }
        if (part == 0.0) {
            result.change = result.marks.size();
        }
    }
    return result;
}

[[nodiscard]] bool beside(std::size_t found, std::size_t change) {
    return found + 1 >= change && found <= change + 1;
}

TEST(WhereToSplit, NamesTheMarkAtTheOneChangeOfASteadyPlayer) {
    std::mt19937 random(1);
    for (const double percent : {2.0, 4.0, 6.0}) {
        const Tapped exact = tapped(percent, 20.0, 0.0, random);
        const std::optional<std::size_t> found = whereToSplit(exact.marks);
        ASSERT_TRUE(found.has_value()) << percent;
        EXPECT_TRUE(beside(*found, exact.change)) << percent << ": " << *found << " for " << exact.change;
    }
}

TEST(WhereToSplit, NamesItWithTapsThatAreOff) {
    std::mt19937 random(2);
    for (const double percent : {2.0, 4.0, 6.0}) {
        std::size_t told = 0;
        std::size_t right = 0;
        for (std::size_t i = 0; i < kTracks; ++i) {
            const Tapped track = tapped(percent, 20.0, kTapOff, random);
            const std::optional<std::size_t> found = whereToSplit(track.marks);
            told += found.has_value() ? 1U : 0U;
            right += found.has_value() && beside(*found, track.change) ? 1U : 0U;
        }
        // The table of ADR 0023: 97% at 2%, then all of them.
        EXPECT_GE(told, percent < 3.0 ? kTracks * 9 / 10 : kTracks * 99 / 100) << percent;
        EXPECT_GE(right, told * 95 / 100) << percent;
    }
}

TEST(WhereToSplit, NamesNothingWhereTheTempoNeverChanges) {
    std::mt19937 random(3);
    EXPECT_FALSE(whereToSplit(tapped(0.0, 20.0, 0.0, random).marks).has_value());
    for (std::size_t i = 0; i < kTracks; ++i) {
        EXPECT_FALSE(whereToSplit(tapped(0.0, 20.0, kTapOff, random).marks).has_value()) << i;
    }
}

TEST(WhereToSplit, NeedsThreeMarksOnEachSideTheMarkIncluded) {
    // A change at the third mark of five.
    const std::vector<Beat> five{{0.0, 0.0}, {2.0, 4.0}, {4.0, 8.0}, {6.4, 12.0}, {8.8, 16.0}};
    EXPECT_EQ(whereToSplit(five), std::optional<std::size_t>(2));
    const std::vector<Beat> four{{0.0, 0.0}, {2.0, 4.0}, {4.4, 8.0}, {6.8, 12.0}};
    EXPECT_FALSE(whereToSplit(four).has_value());
    EXPECT_FALSE(whereToSplit({}).has_value());
}

TEST(WhereToSplit, NamesNothingWhereTheMarksAreAllOnOneCount) {
    const std::vector<Beat> marks{{0.0, 0.0}, {0.2, 0.0}, {0.4, 0.0}, {0.6, 0.0}, {0.8, 0.0}};
    EXPECT_FALSE(whereToSplit(marks).has_value());
}

}  // namespace
}  // namespace muffledduck::beat
