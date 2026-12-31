#include "muffledduck/beat/Marks.hpp"
#include "muffledduck/beat/Match.hpp"
#include "muffledduck/beat/Rises.hpp"

#include "muffledduck/dsp/SignalGenerator.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <iostream>
#include <random>
#include <utility>
#include <vector>

namespace muffledduck::beat {
namespace {

// ---- Beats made without sound ----

[[nodiscard]] Grid gridAt(const std::vector<double>& times, double period, bool steady, float strength = 1.0f) {
    Grid grid;
    grid.first = times.front();
    grid.period = period;
    grid.steady = steady;
    grid.strength = strength;
    for (std::size_t i = 0; i < times.size(); ++i) {
        grid.beats.push_back({times[i], static_cast<double>(i)});
    }
    return grid;
}

[[nodiscard]] Grid regular(double first, double period, std::size_t count, float strength = 1.0f) {
    std::vector<double> times;
    for (std::size_t i = 0; i < count; ++i) {
        times.push_back(first + period * static_cast<double>(i));
    }
    return gridAt(times, period, true, strength);
}

[[nodiscard]] Beats of(const Grid& grid) { return Beats{{grid}}; }

[[nodiscard]] double heard(double start, std::uint32_t tempo, double time) { return start + time * 10000.0 / tempo; }

[[nodiscard]] double heard(const Matched& matched, double time) { return heard(matched.start, matched.tempo, time); }

/// Distance from `time` to the nearest of first + n * period.
[[nodiscard]] double offGrid(double time, double first, double period) {
    return std::fabs(time - first - period * std::round((time - first) / period));
}

TEST(MatchTest, ExactBeatsGiveTheExactTempoAndPlace) {
    for (const double trackPeriod : {0.44, 0.48, 0.5, 0.513, 0.55}) {
        for (const double off : {-0.09, 0.0, 0.07}) {
            const Beats reference = of(regular(0.3, 0.5, 100));
            const Beats track = of(regular(0.2, trackPeriod, 90));
            const double start = 0.3 + off - 0.2;

            const std::optional<Matched> matched = match({reference, 10000, 1.0}, {track, 10000, 1.0 + start});

            ASSERT_TRUE(matched.has_value()) << trackPeriod;
            EXPECT_NEAR(static_cast<double>(matched->tempo), trackPeriod / 0.5 * 10000.0, 1.0) << trackPeriod;
            EXPECT_EQ(matched->count, 1.0);
            EXPECT_EQ(matched->referenceGrid, 0u);
            EXPECT_EQ(matched->trackGrid, 0u);
            EXPECT_LT(matched->apart, 0.002);
            for (const Beat& beat : track.grids[0].beats) {
                const double at = heard(*matched, beat.time);
                EXPECT_LT(offGrid(at, 1.3, 0.5), 0.005) << trackPeriod << " " << beat.count;
            }
            // In the middle it is within 2 ms.
            EXPECT_LT(offGrid(heard(*matched, 0.2 + 45 * trackPeriod), 1.3, 0.5), 0.002) << trackPeriod;
        }
    }
}

/// Every line of `matched` track is on a line of the reference, or halfway between two.
void expectLinesAgree(const Matched& matched, const Grid& reference, const Grid& track, double referenceStart) {
    const std::vector<double> theirs = linesOf(reference);
    const double first = referenceStart + theirs.front();
    const double spacing = theirs[1] - theirs[0];
    for (const double line : linesOf(track)) {
        EXPECT_LT(offGrid(heard(matched, line), first, spacing / 2), 0.005) << line;
    }
}

TEST(MatchTest, SixtyAndOneHundredAndTwentyAreTheSameTempo) {
    const Grid slow = regular(0.5, 1.0, 40);
    const Grid fast = regular(0.3, 0.5, 80);

    const std::optional<Matched> doubled = match({of(slow), 10000, 0.0}, {of(fast), 10000, 0.25});
    ASSERT_TRUE(doubled.has_value());
    EXPECT_EQ(doubled->tempo, 10000u);
    EXPECT_EQ(doubled->count, 0.5);
    EXPECT_DOUBLE_EQ(linesPerMinute(fast) * doubled->count, linesPerMinute(slow));
    expectLinesAgree(*doubled, slow, fast, 0.0);

    const std::optional<Matched> halved = match({of(fast), 10000, 0.25}, {of(slow), 10000, 0.0});
    ASSERT_TRUE(halved.has_value());
    EXPECT_EQ(halved->tempo, 10000u);
    EXPECT_EQ(halved->count, 2.0);
    EXPECT_DOUBLE_EQ(linesPerMinute(slow) * halved->count, linesPerMinute(fast));
    for (const double line : linesOf(slow)) {
        EXPECT_LT(offGrid(heard(*halved, line), 0.55, 0.5), 0.005) << line;
    }
}

/// The reference has a beat every 0.5 s from 0.3; `track` one every 0.48 s. `offset` s is how far the user's placing
/// is from the truth at the beat `anchor` of the track.
void expectAnchorStays(const Grid& reference, double referenceStart, const Grid& track, std::uint32_t tempo,
                       std::size_t anchor, double start) {
    const std::optional<Matched> matched = match({of(reference), 10000, referenceStart}, {of(track), tempo, start});

    ASSERT_TRUE(matched.has_value());
    EXPECT_NEAR(matched->tempo, 9600, 1);
    const double time = track.beats.at(anchor).time;
    EXPECT_LE(std::fabs(heard(*matched, time) - heard(start, tempo, time)), 0.25 + 0.005);
    EXPECT_LT(offGrid(heard(*matched, time), referenceStart + reference.first, 0.5), 0.005);
    EXPECT_GE(matched->start, 0.0);
}

/// The start of a track so that its beat `anchor` is heard at `at`.
[[nodiscard]] double placedAt(const Grid& track, std::size_t anchor, std::uint32_t tempo, double at) {
    return at - track.beats.at(anchor).time * 10000.0 / tempo;
}

// AC40: the first beat heard with the reference keeps its place, not the start.
TEST(MatchTest, TheFirstBeatStaysAfterASilence) {
    const Grid reference = regular(0.3, 0.5, 120);
    for (const double silent : {5.0, 10.0}) {
        for (const double off : {-0.1, 0.1, 0.23}) {
            const Grid track = regular(silent, 0.48, 100);
            const double start = placedAt(track, 0, 10000, silent + 0.3 + 2.0 + off);
            expectAnchorStays(reference, 2.0, track, 10000, 0, start);
        }
    }
}

TEST(MatchTest, TheFirstBeatStaysWhenTheTrackEntersLate) {
    const Grid reference = regular(0.3, 0.5, 120);
    const Grid track = regular(0.2, 0.48, 60);
    expectAnchorStays(reference, 0.0, track, 10000, 0, placedAt(track, 0, 10000, 0.3 + 16 * 0.5 + 0.08));
}

TEST(MatchTest, TheFirstBeatHeardWithTheReferenceStaysWhenTheTrackBeganBefore) {
    const Grid reference = regular(0.3, 0.5, 100);
    const Grid track = regular(0.2, 0.48, 100);
    // The beat 16 of the track is under the first of the reference, which starts at 10 s.
    expectAnchorStays(reference, 10.0, track, 10000, 16, placedAt(track, 16, 10000, 10.3 - 0.06));
}

TEST(MatchTest, TheFirstBeatStaysOnATrackAlreadyFaster) {
    const Grid reference = regular(0.3, 0.5, 120);
    const Grid track = regular(5.0, 0.48, 100);
    expectAnchorStays(reference, 2.0, track, 10400, 0, placedAt(track, 0, 10400, 5.0 + 2.3 + 0.09));
}

TEST(MatchTest, AStartBeforeZeroGoesOnByWholeSteps) {
    const Beats reference = of(regular(0.05, 0.5, 100));
    const Beats track = of(regular(3.0, 0.5, 80));

    const std::optional<Matched> matched = match({reference, 10000, 0.0}, {track, 10000, -2.9});

    ASSERT_TRUE(matched.has_value());
    EXPECT_GE(matched->start, 0.0);
    EXPECT_LT(matched->start, 0.5);
    EXPECT_LT(offGrid(heard(*matched, 3.0), 0.05, 0.5), 0.002);
}

TEST(MatchTest, AStartOfZeroStaysThere) {
    const Beats reference = of(regular(0.2, 0.5, 100));
    const Beats track = of(regular(0.2008, 0.5, 80));

    const std::optional<Matched> matched = match({reference, 10000, 0.0}, {track, 10000, 0.0});

    ASSERT_TRUE(matched.has_value());
    EXPECT_EQ(matched->start, 0.0);
}

TEST(MatchTest, StrongHitsHalfwayMakeTheStepShorter) {
    Grid reference = regular(0.3, 0.5, 100);
    const Grid track = regular(0.3, 0.5, 80);

    // 0.26 s away is nearest to the next beat,
    const std::optional<Matched> beats = match({of(reference), 10000, 0.0}, {of(track), 10000, 0.26});
    ASSERT_TRUE(beats.has_value());
    EXPECT_NEAR(beats->start, 0.5, 0.002);

    // but to the place halfway when that is one too.
    reference.between = 0.9f;
    const std::optional<Matched> halves = match({of(reference), 10000, 0.0}, {of(track), 10000, 0.26});
    ASSERT_TRUE(halves.has_value());
    EXPECT_NEAR(halves->start, 0.25, 0.002);
}

TEST(MatchTest, TheReferenceGoesOnAlongItsLine) {
    const Beats reference = of(regular(20.0, 0.5, 16));
    const Beats track = of(regular(0.2, 0.48, 120));

    const std::optional<Matched> matched = match({reference, 10000, 0.0}, {track, 10000, 0.0});

    ASSERT_TRUE(matched.has_value());
    EXPECT_NEAR(matched->tempo, 9600, 1);
    EXPECT_LT(matched->apart, 0.002);
}

TEST(MatchTest, TheTempoOfTheReferenceCounts) {
    const Beats reference = of(regular(0.3, 0.55, 100));
    const Beats track = of(regular(0.3, 0.5, 80));

    const std::optional<Matched> matched = match({reference, 11000, 0.0}, {track, 10000, 0.0});

    ASSERT_TRUE(matched.has_value());
    EXPECT_EQ(matched->tempo, 10000u);
}

TEST(MatchTest, AnotherCountOfTheTrackGivesItsLines) {
    // The strongest counts three for two.
    const Beats track{{regular(0.2, 1.0 / 3.0, 150, 1.0f), regular(0.2, 0.5, 100, 0.9f)}};
    const Beats reference = of(regular(0.3, 0.5, 100));

    const std::optional<Matched> matched = match({reference, 10000, 0.0}, {track, 10000, 0.1});

    ASSERT_TRUE(matched.has_value());
    EXPECT_EQ(matched->trackGrid, 1u);
    EXPECT_EQ(matched->referenceGrid, 0u);
    EXPECT_EQ(matched->tempo, 10000u);
    expectLinesAgree(*matched, reference.grids[matched->referenceGrid], track.grids[matched->trackGrid], 0.0);
}

TEST(MatchTest, TwoAnswersAboutAsGoodAreNotSure) {
    const Beats reference = of(regular(0.3, 0.5, 100));

    const Beats close{{regular(0.3, 0.5, 80), regular(0.3, 0.52, 80)}};
    EXPECT_FALSE(match({reference, 10000, 0.0}, {close, 10000, 0.0}).has_value());

    const Beats farther{{regular(0.3, 0.5, 80), regular(0.3, 0.56, 80)}};
    EXPECT_TRUE(match({reference, 10000, 0.0}, {farther, 10000, 0.0}).has_value());

    const Beats weaker{{regular(0.3, 0.5, 80), regular(0.3, 0.52, 80, 0.8f)}};
    EXPECT_TRUE(match({reference, 10000, 0.0}, {weaker, 10000, 0.0}).has_value());

    // Within 1% of each other they are one answer.
    const Beats same{{regular(0.3, 0.5, 80), regular(0.3, 0.502, 80)}};
    EXPECT_TRUE(match({reference, 10000, 0.0}, {same, 10000, 0.0}).has_value());
}

TEST(MatchTest, ATempoOfOneHundredAndFiftyIsCountedAnotherWay) {
    const Beats reference = of(regular(0.3, 0.5, 100));
    const Beats track = of(regular(0.3, 0.75, 80));

    const std::optional<Matched> matched = match({reference, 10000, 0.0}, {track, 10000, 0.0});

    ASSERT_TRUE(matched.has_value());
    EXPECT_EQ(matched->tempo, 7500u);
    EXPECT_EQ(matched->count, 2.0);
}

TEST(MatchTest, TheTempoIsAlwaysWithin70And150) {
    const Beats reference = of(regular(0.3, 0.5, 100));
    for (double period = 0.25; period < 1.5; period *= 1.013) {
        const std::optional<Matched> matched =
            match({reference, 10000, 0.0}, {of(regular(0.3, period, 80)), 10000, 0.0});
        if (matched.has_value()) {
            EXPECT_GE(matched->tempo, 7000u) << period;
            EXPECT_LE(matched->tempo, 15000u) << period;
        }
    }
}

TEST(MatchTest, NoBeatsAreNotSure) {
    const Beats reference = of(regular(0.3, 0.5, 100));
    const Beats none;
    EXPECT_FALSE(match({reference, 10000, 0.0}, {none, 10000, 0.0}).has_value());
    EXPECT_FALSE(match({none, 10000, 0.0}, {reference, 10000, 0.0}).has_value());
}

TEST(MatchTest, BeatsThatDoNotFollowAreNotSure) {
    std::mt19937 random(3);
    std::uniform_real_distribution<double> jitter(-0.24, 0.24);
    std::vector<double> times;
    for (int i = 0; i < 80; ++i) {
        times.push_back(1.0 + 0.5 * i + jitter(random));
    }

    EXPECT_FALSE(
        match({of(regular(0.3, 0.5, 100)), 10000, 0.0}, {of(gridAt(times, 0.5, false)), 10000, 0.0}).has_value());
}

/// Beats of a player whose speed goes evenly from 2% under to 2% over, over `seconds`.
[[nodiscard]] std::vector<double> drifting(double seconds, double period) {
    std::vector<double> times;
    for (double at = 0.3; at < seconds + 0.3;) {
        times.push_back(at);
        at += period / (0.98 + 0.04 * (at - 0.3) / seconds);
    }
    return times;
}

// AC44.
TEST(MatchTest, ADriftIsSaidAsItIsOrNotMatched) {
    for (const double period : {0.4, 0.5, 0.7}) {
        for (const double seconds : {30.0, 45.0, 60.0}) {
            const std::vector<double> times = drifting(seconds, period);
            const double average = (times.back() - times.front()) / static_cast<double>(times.size() - 1);
            const Beats reference = of(regular(0.3, average, times.size() + 40));

            const std::optional<Matched> matched =
                match({reference, 10000, 0.0}, {of(gridAt(times, average, false)), 10000, 0.0});

            ASSERT_TRUE(matched.has_value()) << period << " " << seconds;
            // Each beat of the track against its own of the reference: the nearest one would hide more than half a
            // beat.
            const double step = average > 0.6 ? average / 2.0 : average;
            const std::size_t middle = times.size() / 2;
            const double shift =
                step *
                std::round((heard(*matched, times[middle]) - 0.3 - average * static_cast<double>(middle)) / step);
            double largest = 0.0;
            for (std::size_t i = 0; i < times.size(); ++i) {
                const double theirs = 0.3 + average * static_cast<double>(i) + shift;
                largest = std::max(largest, std::fabs(heard(*matched, times[i]) - theirs));
            }
            EXPECT_GT(matched->apart, 0.05) << period << " " << seconds;
            EXPECT_NEAR(matched->apart, largest, 0.06) << period << " " << seconds;
        }
    }
}

TEST(MatchTest, ADriftOverTwoMinutesIsNotMatched) {
    const std::vector<double> times = drifting(120.0, 0.5);
    const double average = (times.back() - times.front()) / static_cast<double>(times.size() - 1);
    const Beats reference = of(regular(0.3, average, times.size() + 40));

    EXPECT_FALSE(match({reference, 10000, 0.0}, {of(gridAt(times, average, false)), 10000, 0.0}).has_value());
}

TEST(MatchTest, ASecondMatchChangesNothing) {
    std::mt19937 random(5);
    std::uniform_real_distribution<double> jitter(-0.012, 0.012);
    for (int round = 0; round < 50; ++round) {
        const double period = 0.44 + 0.002 * round;
        std::vector<double> times;
        for (int i = 0; i < 60; ++i) {
            times.push_back(1.0 + period * i + jitter(random));
        }
        const Beats reference = of(regular(0.3, 0.5, 80));
        const Beats track = of(gridAt(times, period, true));
        const std::optional<Matched> first = match({reference, 10000, 0.0}, {track, 10000, 0.1});
        ASSERT_TRUE(first.has_value()) << round;

        const std::optional<Matched> second = match({reference, 10000, 0.0}, {track, first->tempo, first->start});

        ASSERT_TRUE(second.has_value()) << round;
        EXPECT_EQ(second->tempo, first->tempo) << round;
        EXPECT_EQ(second->start, first->start) << round;
    }
}

/// A second and a third Match keep what the first found. Returns the first. Empty: not sure.
std::optional<Matched> expectStays(const Placed& reference, const Beats& track, std::uint32_t tempo, double start) {
    const std::optional<Matched> first = match(reference, {track, tempo, start});
    std::optional<Matched> before = first;
    for (int again = 0; again < 2 && before.has_value(); ++again) {
        const std::optional<Matched> next = match(reference, {track, before->tempo, before->start});
        EXPECT_TRUE(next.has_value());
        if (next.has_value()) {
            EXPECT_EQ(next->tempo, before->tempo);
            EXPECT_EQ(next->start, before->start);
        }
        before = next;
    }
    return first;
}

// The case of the review: each Match moved this track by one more beat.
TEST(MatchTest, ADriftingTrackStaysWhereItWasMatched) {
    constexpr double kAverage = 0.400105;
    std::vector<double> times = drifting(60.0, 0.4);
    times.resize(150);
    ASSERT_NEAR((times.back() - times.front()) / 149.0, kAverage, 1e-6);
    const Beats reference = of(regular(0.3, kAverage, 190));
    const Beats track = of(gridAt(times, kAverage, false));

    const std::optional<Matched> matched = expectStays({reference, 10000, 2.0}, track, 10000, 1.80);

    ASSERT_TRUE(matched.has_value());
    // Moved by one beat on purpose, it stays on that beat.
    const std::optional<Matched> moved =
        match({reference, 10000, 2.0}, {track, matched->tempo, matched->start + kAverage});
    ASSERT_TRUE(moved.has_value());
    EXPECT_EQ(moved->tempo, matched->tempo);
    EXPECT_EQ(moved->start, matched->start + kAverage);
}

TEST(MatchTest, RandomDriftingPairsStayWhereTheyWereMatched) {
    std::mt19937 random(7);
    const auto uniform = [&random](double low, double high) {
        return std::uniform_real_distribution<double>(low, high)(random);
    };
    // Beats whose speed changes evenly by `drift` over all of them.
    const auto beats = [](double period, double drift, int count) {
        std::vector<double> times;
        double at = 0.3;
        for (int i = 0; i < count; ++i) {
            times.push_back(at);
            at += period / (1.0 - drift / 2.0 + drift * i / count);
        }
        return times;
    };
    int matched = 0;
    for (int pair = 0; pair < 1000; ++pair) {
        const double period = uniform(0.3, 0.9);
        const int count = static_cast<int>(uniform(30.0, 60.0) / period);
        const std::vector<double> theirs = beats(period, uniform(-0.04, 0.04), count + 30);
        const double own = period * uniform(0.9, 1.1);
        const std::vector<double> times = beats(own, uniform(-0.04, 0.04), count);
        const Beats reference = of(gridAt(theirs, (theirs.back() - theirs.front()) / (count + 29), false));
        const Beats track = of(gridAt(times, (times.back() - times.front()) / (count - 1), false));
        SCOPED_TRACE(pair);

        const std::optional<Matched> first =
            expectStays({reference, 10000, 2.0}, track, 10000, 2.0 + uniform(-0.2, 0.2) * period);

        matched += first.has_value() ? 1 : 0;
        ASSERT_FALSE(HasFailure());
    }
    EXPECT_GT(matched, 700);
}

TEST(MatchTest, AStepLongerThanSixTenthsIsHalved) {
    Grid reference = regular(0.3, 1.0, 60);
    const Grid track = regular(0.3, 1.0, 50);

    // 0.3 s away is nearest to halfway between the beats.
    const std::optional<Matched> halved = match({of(reference), 10000, 1.0}, {of(track), 10000, 1.3});
    ASSERT_TRUE(halved.has_value());
    EXPECT_NEAR(halved->start, 1.5, 0.002);

    // Halved already, it is not halved again for what is between the beats.
    reference.between = 0.9f;
    const std::optional<Matched> once = match({of(reference), 10000, 1.0}, {of(track), 10000, 1.15});
    ASSERT_TRUE(once.has_value());
    EXPECT_NEAR(once->start, 1.0, 0.002);
}

// Under 100 BPM a beat is over 0.6 s: the halved step would put marks halfway between the lines.
TEST(MatchTest, TheFirstMarkGoesOntoTheNearestLineOfASlowReference) {
    for (const double bpm : {60.0, 75.0, 90.0, 99.0}) {
        const double period = 60.0 / bpm;
        const Grid reference = regular(0.3, period, 100);
        const double beat = 1.05 * period;
        const std::vector<double> marks{0.2, 0.2 + beat, 0.2 + 2 * beat, 0.2 + 5 * beat, 0.2 + 8 * beat};
        const Grid track = beatsOfMarks(marks, nullptr, period, 30.0).grid;
        const double line = 0.3 + 10 * period;
        for (const double off : {-period / 3, period / 3}) {
            const std::optional<Matched> matched =
                match({of(reference), 10000, 0.0}, {of(track), 10000, line + off - marks.front()}, true);

            ASSERT_TRUE(matched.has_value()) << bpm;
            EXPECT_NEAR(heard(*matched, marks.front()), line, 0.02) << bpm << " " << off;
            for (const double mark : marks) {
                EXPECT_LT(offGrid(heard(*matched, mark), 0.3, period), 0.02) << bpm << " " << off << " " << mark;
            }
        }
    }
}

TEST(MatchTest, AShortStepIsNotHalved) {
    Grid reference = regular(0.3, 0.28, 100);
    reference.between = 0.9f;
    const Grid track = regular(0.3, 0.28, 80);

    const std::optional<Matched> matched = match({of(reference), 10000, 1.0}, {of(track), 10000, 1.11});

    ASSERT_TRUE(matched.has_value());
    EXPECT_NEAR(matched->start, 1.0, 0.002);
}

// A grid whose beats do not agree with its period: the fit follows the beats, out of the limits of a tempo.
TEST(MatchTest, AFitOutside70To150IsNoMatch) {
    const Beats reference = of(regular(0.3, 0.5, 100));
    for (const double spacing : {0.3, 0.8}) {
        Grid track = regular(0.3, spacing, 60);
        track.period = 0.5;

        EXPECT_FALSE(match({reference, 10000, 0.0}, {of(track), 10000, 0.0}).has_value()) << spacing;
    }
}

TEST(MatchTest, AlmostRightIsLeftAlone) {
    const Beats reference = of(regular(0.3, 0.5, 100));
    const Beats track = of(regular(0.3, 0.48, 80));
    const double start = 0.3 - 0.3 / 0.96 + 0.5 + 0.003;

    const std::optional<Matched> matched = match({reference, 10000, 0.0}, {track, 9602, start});

    ASSERT_TRUE(matched.has_value());
    EXPECT_EQ(matched->tempo, 9602u);
    EXPECT_EQ(matched->start, start);
}

// ---- AC39: pairs of synthetic drums, strummed guitar and bass, with sharp attacks ----
//
// The patterns are those of the sets on which ADR 0019 was measured: 9 drum styles, 7 strums and 6 bass lines, shuffles
// and triplets included, each hit up to 10 ms off.

constexpr std::uint32_t kRate = 8000;
constexpr double kSeconds = 30.0;

enum class Kind { Drums, Guitar, Bass };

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

/// Adds `hit` at `at` for `seconds` at most, faded out over its last 10 ms.
void add(std::vector<float>& sound, double at, double seconds, const std::vector<float>& hit, float level) {
    const std::size_t first = static_cast<std::size_t>(std::max(0.0, at) * kRate);
    if (first >= sound.size()) {
        return;
    }
    const std::size_t count = std::min({static_cast<std::size_t>(seconds * kRate), sound.size() - first, hit.size()});
    const std::size_t fade = kRate / 100;
    for (std::size_t i = 0; i < count; ++i) {
        const float gain = std::min(1.0f, static_cast<float>(count - i) / static_cast<float>(fade));
        sound[first + i] += level * gain * hit[i];
    }
}

/// A tone or noise of amplitude 1 that dies away.
[[nodiscard]] std::vector<float> dying(dsp::SignalSpec spec, double decay) {
    spec.amplitude = 1.0f;
    spec.decaySeconds = decay;
    return dsp::generateSignal(spec, kRate, static_cast<std::size_t>(std::min(2.0, 6.0 * decay) * kRate));
}

struct Track {
    Beats beats;
    double period = 0;
    double first = 0;  ///< Of the first beat.
};

enum class Drum { Kick, Snare, Hat, OpenHat, Ride };

struct Hit {
    double position = 0;  ///< Beats from the start of the bar of 4.
    Drum drum = Drum::Kick;
    float strength = 1.0f;
};

/// One bar of each of the 9 styles.
[[nodiscard]] std::vector<Hit> drumBar(int style) {
    std::vector<Hit> bar;
    const auto hit = [&bar](double position, Drum drum, float strength) { bar.push_back({position, drum, strength}); };
    const auto backbeat = [&hit]() {
        hit(0.0, Drum::Kick, 1.0f);
        hit(2.0, Drum::Kick, 0.95f);
        hit(1.0, Drum::Snare, 0.95f);
        hit(3.0, Drum::Snare, 0.95f);
    };
    switch (style) {
        case 0:    // rock
        case 1:    // in sixteenths
        case 2:    // half time
        case 7: {  // sparse
            const int division = style == 1 ? 4 : 2;
            for (int i = 0; style != 7 && i < 4 * division; ++i) {
                hit(static_cast<double>(i) / division, Drum::Hat, i % division == 0 ? 0.7f : 0.5f);
            }
            if (style == 2) {
                hit(0.0, Drum::Kick, 1.0f);
                hit(2.0, Drum::Snare, 0.95f);
                hit(1.5, Drum::Kick, 0.85f);
            } else {
                backbeat();
                hit(2.5, Drum::Kick, 0.8f);
            }
            break;
        }
        case 3:  // four on the floor
            for (int i = 0; i < 4; ++i) {
                hit(i, Drum::Kick, 1.0f);
                hit(i + 0.5, Drum::OpenHat, 0.7f);
            }
            hit(1.0, Drum::Snare, 0.9f);
            hit(3.0, Drum::Snare, 0.9f);
            break;
        case 4:  // funk
            for (int i = 0; i < 16; ++i) {
                hit(i / 4.0, Drum::Hat, i % 4 == 0 ? 0.75f : 0.5f);
            }
            for (const double position : {0.0, 0.75, 2.5}) {
                hit(position, Drum::Kick, 0.95f);
            }
            hit(1.0, Drum::Snare, 1.0f);
            hit(3.0, Drum::Snare, 1.0f);
            hit(1.75, Drum::Snare, 0.4f);
            hit(2.25, Drum::Snare, 0.4f);
            break;
        case 5:  // shuffle
            for (int i = 0; i < 4; ++i) {
                hit(i, Drum::Hat, 0.75f);
                hit(i + 2.0 / 3.0, Drum::Hat, 0.55f);
            }
            backbeat();
            break;
        case 6:  // ride
            for (int i = 0; i < 4; ++i) {
                hit(i, Drum::Ride, 0.8f);
            }
            for (const double position : {1.0, 3.0}) {
                hit(position + 2.0 / 3.0, Drum::Ride, 0.6f);
                hit(position, Drum::Hat, 0.7f);
            }
            hit(0.0, Drum::Kick, 0.6f);
            break;
        default:  // triplets
            for (int i = 0; i < 12; ++i) {
                hit(i / 3.0, Drum::Hat, i % 3 == 0 ? 0.75f : 0.5f);
            }
            backbeat();
            break;
    }
    return bar;
}

class Band {
public:
    explicit Band(std::uint32_t seed)
        : m_random(seed),
          m_kick(dying(dsp::SignalSpec::sine(65.0), 0.07)),
          m_click(dying(dsp::SignalSpec::noise(1.0f, 11), 0.004)),
          m_snare(dying(dsp::SignalSpec::noise(1.0f, 12), 0.04)),
          m_hat(dying(dsp::SignalSpec::noise(1.0f, 13), 0.008)),
          m_openHat(dying(dsp::SignalSpec::noise(1.0f, 14), 0.05)),
          m_ride(dying(dsp::SignalSpec::noise(1.0f, 15), 0.03)) {
        for (const std::vector<double>& chord : kChords) {
            std::vector<std::vector<float>> strings;
            for (const double frequency : chord) {
                strings.push_back(dying(dsp::SignalSpec::guitarLike(frequency), 0.3));
            }
            m_strings.push_back(std::move(strings));
        }
        for (const double frequency : {41.2, 49.0, 55.0, 61.7}) {
            m_bass.push_back(dying(dsp::SignalSpec::guitarLike(frequency), 0.4));
        }
    }

    [[nodiscard]] double uniform(double low, double high) {
        return std::uniform_real_distribution<double>(low, high)(m_random);
    }

    [[nodiscard]] Track play(Kind kind, double bpm) {
        Track track;
        track.period = 60.0 / bpm;
        track.first = uniform(0.05, 1.5);
        std::vector<float> sound(static_cast<std::size_t>(kSeconds * kRate), 0.0f);
        const int style = pick(kind == Kind::Drums ? 9 : kind == Kind::Guitar ? 7 : 6);
        const int bars = static_cast<int>((kSeconds - track.first) / (4.0 * track.period)) + 1;
        for (int bar = 0; bar < bars; ++bar) {
            if (kind == Kind::Drums) {
                drums(sound, track, bar, style);
            } else if (kind == Kind::Guitar) {
                guitar(sound, track, bar, style);
            } else {
                bass(sound, track, bar, style);
            }
        }
        Memory memory(std::move(sound));
        Rises rises(memory, kRate);
        while (!rises.step()) {
        }
        track.beats = findBeats(rises.values());
        return track;
    }

private:
    /// 0 to count - 1.
    [[nodiscard]] int pick(int count) { return static_cast<int>(m_random() % static_cast<std::uint32_t>(count)); }

    /// The time of `position` beats after the first, up to 10 ms off.
    [[nodiscard]] double when(const Track& track, double position) {
        return track.first + position * track.period + uniform(-0.01, 0.01);
    }

    void drums(std::vector<float>& sound, const Track& track, int bar, int style) {
        for (const Hit& hit : drumBar(style)) {
            const double at = when(track, 4.0 * bar + hit.position);
            const float level = hit.strength * static_cast<float>(uniform(0.95, 1.05));
            switch (hit.drum) {
                case Drum::Kick:
                    add(sound, at, 0.3, m_kick, 0.6f * level);
                    add(sound, at, 0.05, m_click, 0.15f * level);
                    break;
                case Drum::Snare:
                    add(sound, at, 0.25, m_snare, 0.4f * level);
                    break;
                case Drum::Hat:
                    add(sound, at, 0.05, m_hat, 0.18f * level);
                    break;
                case Drum::OpenHat:
                    add(sound, at, 0.25, m_openHat, 0.15f * level);
                    break;
                case Drum::Ride:
                    add(sound, at, 0.2, m_ride, 0.15f * level);
                    break;
            }
        }
    }

    void guitar(std::vector<float>& sound, const Track& track, int bar, int style) {
        static const std::vector<std::vector<double>> kStrums{
            {0.0, 1.0, 2.0, 3.0},
            {0.0, 1.0, 1.5, 2.5, 3.0, 3.5},
            {0.0, 1.5, 2.0, 3.0, 3.5},
            {0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 3.5},
            {0.0, 1.0, 1.5, 2.0, 3.0, 3.5},
            {0.0, 0.75, 1.5, 2.0, 2.75, 3.5},
            {0.0, 2.0 / 3.0, 1.0, 5.0 / 3.0, 2.0, 8.0 / 3.0, 3.0, 11.0 / 3.0}};
        const std::vector<double>& pattern = kStrums[static_cast<std::size_t>(style)];
        const std::vector<std::vector<float>>& chord = m_strings[static_cast<std::size_t>(bar) % m_strings.size()];
        for (std::size_t j = 0; j < pattern.size(); ++j) {
            const double next = j + 1 < pattern.size() ? pattern[j + 1] : 4.0;
            const double at = when(track, 4.0 * bar + pattern[j]);
            // Between the beats the hand goes up: softer, the high strings first, and only four.
            const bool up = pattern[j] != std::floor(pattern[j]);
            const float level = static_cast<float>(uniform(0.09, 0.11)) * (up ? 0.6f : 1.0f);
            const std::size_t count = up ? 4 : chord.size();
            for (std::size_t i = 0; i < count; ++i) {
                const std::size_t string = up ? chord.size() - 1 - i : i;
                add(sound, at + 0.008 * static_cast<double>(i), 0.95 * (next - pattern[j]) * track.period,
                    chord[string], level);
            }
        }
    }

    void bass(std::vector<float>& sound, const Track& track, int bar, int style) {
        static const std::vector<std::vector<double>> kLines{
            {0.0, 1.0, 2.0, 3.0}, {0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 3.5},
            {0.0, 1.5, 2.0, 3.5}, {0.0, 0.75, 1.5, 2.0, 3.0},
            {0.0, 2.0, 3.0},      {0.0, 2.0}};
        const std::vector<double>& pattern = kLines[static_cast<std::size_t>(style)];
        for (std::size_t j = 0; j < pattern.size(); ++j) {
            const double next = j + 1 < pattern.size() ? pattern[j + 1] : 4.0;
            const std::vector<float>& note = m_bass[static_cast<std::size_t>(pick(4))];
            add(sound, when(track, 4.0 * bar + pattern[j]), 0.9 * (next - pattern[j]) * track.period, note,
                static_cast<float>(uniform(0.4, 0.55)));
        }
    }

    static const std::vector<std::vector<double>> kChords;

    std::mt19937 m_random;
    std::vector<float> m_kick;
    std::vector<float> m_click;
    std::vector<float> m_snare;
    std::vector<float> m_hat;
    std::vector<float> m_openHat;
    std::vector<float> m_ride;
    std::vector<std::vector<std::vector<float>>> m_strings;
    std::vector<std::vector<float>> m_bass;
};

const std::vector<std::vector<double>> Band::kChords{{82.4, 123.5, 164.8, 207.7, 246.9, 329.6},
                                                     {110.0, 164.8, 220.0, 277.2, 329.6},
                                                     {98.0, 123.5, 146.8, 196.0, 246.9, 392.0}};

struct Score {
    int pairs = 0;
    int right = 0;  ///< Within 0.04 s from the first beat to the last.
    int close = 0;  ///< Within 0.02 s.
    int wrong = 0;
    int unsure = 0;
    int tempoWrong = 0;
};

TEST(MatchTest, Ac39PairsOfDrumsGuitarAndBass) {
    Score plain;
    Score withBass;
    Band band(1);
    for (int pair = 0; pair < 100; ++pair) {
        // 60 pairs of drums and guitar, 40 with a bass.
        const Kind first = pair % 2 == 0 ? Kind::Drums : Kind::Guitar;
        Kind second = pair % 4 < 2 ? Kind::Drums : Kind::Guitar;
        if (pair >= 60) {
            second = Kind::Bass;
        }
        const double bpm = band.uniform(60.0, 180.0);
        const double other = std::clamp(bpm * std::exp(band.uniform(-std::log(1.15), std::log(1.15))), 60.0, 180.0);
        const Track reference = band.play(first, bpm);
        const Track track = band.play(second, other);
        const double truth = track.period / reference.period;
        // The first beats within a fifth of a beat of each other, as heard before Match: the track at 100%.
        const double start = 2.0 + reference.first - track.first + band.uniform(-0.2, 0.2) * reference.period;

        const std::optional<Matched> matched = match({reference.beats, 10000, 2.0}, {track.beats, 10000, start});

        Score& score = pair < 60 ? plain : withBass;
        ++score.pairs;
        if (!matched.has_value()) {
            ++score.unsure;
            continue;
        }
        if (std::fabs(matched->tempo / 10000.0 / truth - 1.0) > 0.001) {
            ++score.tempoWrong;
        }
        double largest = 0.0;
        for (double time = track.first; time < kSeconds - 0.2; time += track.period) {
            const double wanted = 2.0 + reference.first + (time - track.first) / truth;
            largest = std::max(largest, std::fabs(heard(*matched, time) - wanted));
        }
        score.close += largest <= 0.02 ? 1 : 0;
        score.right += largest <= 0.04 ? 1 : 0;
        score.wrong += largest > 0.04 ? 1 : 0;
    }

    for (const Score& score : {plain, withBass}) {
        std::cout << "AC39: " << score.pairs << " pairs, within 0.02 s " << score.close << ", within 0.04 s "
                  << score.right << ", wrong " << score.wrong << ", not sure " << score.unsure << ", tempo wrong "
                  << score.tempoWrong << '\n';
    }
    EXPECT_GE(plain.right, plain.pairs * 9 / 10);
    EXPECT_LE(plain.wrong, plain.pairs / 20);
    EXPECT_GE(withBass.right, withBass.pairs * 3 / 4);
    EXPECT_LE(withBass.wrong, withBass.pairs / 5);
    EXPECT_LE(plain.tempoWrong + withBass.tempoWrong, 1);
}

TEST(MatchTest, AlongTheLinesNothingIsFarFromOneLineAndThePlaceMovesByWholeBeats) {
    // 0.8 s a beat: without bending, the place can move by half of it.
    const Beats reference = of(regular(0.3, 0.8, 80));
    std::vector<double> times;
    for (int i = 0; i < 80; ++i) {
        times.push_back(0.3 + 0.8 * i + (i >= 25 && i < 65 ? 0.35 : 0.0));
    }
    const Beats track = of(gridAt(times, 0.8, false));

    EXPECT_FALSE(match({reference, 10000, 0.0}, {track, 10000, 0.05}).has_value());
    const std::optional<Matched> along = match({reference, 10000, 0.0}, {track, 10000, 0.05}, false, true);
    ASSERT_TRUE(along.has_value());
    EXPECT_NEAR(along->shift, std::round(along->shift), 1e-9);
    // And a start before 0:00 is left to the caller.
    const Beats late = of(regular(0.5, 0.8, 80));
    const std::optional<Matched> early = match({reference, 10000, 0.0}, {late, 10000, 0.0}, false, true);
    ASSERT_TRUE(early.has_value());
    EXPECT_LT(early->start, 0.0);
    EXPECT_GE(match({reference, 10000, 0.0}, {late, 10000, 0.0})->start, 0.0);
}

}  // namespace
}  // namespace muffledduck::beat
