#include "muffledduck/beat/Marks.hpp"
#include "muffledduck/beat/Sections.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <random>
#include <stdexcept>
#include <vector>

namespace muffledduck::beat {
namespace {

constexpr double kFirst = 0.2;  ///< The first beat of the reference.
constexpr double kBeat = 0.5;

[[nodiscard]] Beats reference() {
    Grid grid;
    grid.first = kFirst;
    grid.period = kBeat;
    grid.strength = 1.0f;
    grid.steady = true;
    for (int i = 0; i < 300; ++i) {
        grid.beats.push_back({kFirst + kBeat * i, static_cast<double>(i)});
    }
    return Beats{{grid}};
}

/// A section of the player: `beats` beats of `period`, marked where `marks` says.
struct Played {
    double period = kBeat;
    int beats = 16;
    std::vector<int> marks;
};

/// The sections of a track and, of each, the times of its marks as they were tapped, up to `tap` seconds off.
struct Track {
    std::vector<Section> sections;
    std::vector<std::vector<double>> marks;
};

/// Marks three beats of each section: at its splits, and four beats from a split or an end.
[[nodiscard]] std::vector<Played> plan(const std::vector<double>& periods, const std::vector<int>& beats) {
    std::vector<Played> played;
    for (std::size_t i = 0; i < periods.size(); ++i) {
        std::vector<int> marks{4, 8, beats[i]};
        if (i > 0) {
            marks = {0, 4, beats[i]};
        }
        played.push_back({periods[i], beats[i], marks});
    }
    return played;
}

/// A section of `length` seconds, marked at `marks`, its beats counted `period` apart.
[[nodiscard]] Section sectionOf(const std::vector<double>& marks, double period, double length) {
    Grid beats;
    beats.period = period;
    Section section;
    section.length = length;
    section.beats = Beats{{beatsOfMarks(marks, &beats, period, length).grid}};
    return section;
}

[[nodiscard]] Track trackOf(const std::vector<Played>& played, double tap = 0.0, std::uint32_t seed = 1) {
    std::mt19937 random(seed);
    std::uniform_real_distribution<double> off(-tap, tap);
    Track track;
    double startOff = 0.0;  ///< Of the split at the start of the section: both sections have it.
    for (std::size_t i = 0; i < played.size(); ++i) {
        const Played& part = played[i];
        const double endOff = i + 1 < played.size() ? off(random) : 0.0;
        const double length = part.period * part.beats;
        std::vector<double> marks;
        for (const int beat : part.marks) {
            const bool split = (beat == 0 && i > 0) || (beat == part.beats && i + 1 < played.size());
            const double error = split ? (beat == 0 ? startOff : endOff) : off(random);
            marks.push_back(part.period * beat + error - startOff);
        }
        // Counted by the beats of the player, as a found beat would: this is about matching, not counting.
        Section section = sectionOf(marks, part.period, length + endOff - startOff);
        track.sections.push_back(section);
        track.marks.push_back(marks);
        startOff = endOff;
    }
    return track;
}

[[nodiscard]] double offLine(double time) {
    return std::fabs(time - kFirst - kBeat * std::round((time - kFirst) / kBeat));
}

/// Of each mark, in order: how far it is from a line of the reference after `matched`.
[[nodiscard]] std::vector<double> distances(const Track& track, const MatchedSections& matched) {
    std::vector<double> off;
    double at = matched.start;
    for (std::size_t i = 0; i < track.sections.size(); ++i) {
        const double slope = 10000.0 / matched.tempos[i];
        for (const double time : track.marks[i]) {
            off.push_back(offLine(at + time * slope));
        }
        at += track.sections[i].length * slope;
    }
    return off;
}

[[nodiscard]] double largest(const std::vector<double>& values) {
    return values.empty() ? 0.0 : *std::max_element(values.begin(), values.end());
}

/// About where the user drags the first beat to a line.
constexpr double kStart = 10 * kBeat + 0.1;

[[nodiscard]] std::optional<MatchedSections> matched(const Track& track, double start = kStart) {
    const Beats theirs = reference();
    return matchSections({theirs, 10000, 0.0}, track.sections, start);
}

/// The marks are on the lines, and a second match changes nothing.
void expectInStep(Track track) {
    const std::optional<MatchedSections> once = matched(track);
    ASSERT_TRUE(once.has_value());
    EXPECT_LT(largest(distances(track, *once)), 0.005);
    EXPECT_LT(largest(once->apart), 0.005);

    for (std::size_t i = 0; i < track.sections.size(); ++i) {
        track.sections[i].tempo = once->tempos[i];
    }
    const std::optional<MatchedSections> twice = matched(track, once->start);
    ASSERT_TRUE(twice.has_value());
    EXPECT_EQ(twice->tempos, once->tempos);
    EXPECT_EQ(twice->start, once->start);
}

const std::vector<double> kPeriods{0.5, 0.53, 0.5, 0.471};
const std::vector<int> kBeats{16, 20, 24, 16};

TEST(SectionsTest, TwoAndFourSectionsGetTheirTemposAndStayInStep) {
    for (const std::size_t count : {2u, 4u}) {
        const Track track = trackOf(plan({kPeriods.begin(), kPeriods.begin() + static_cast<long>(count)},
                                         {kBeats.begin(), kBeats.begin() + static_cast<long>(count)}));
        expectInStep(track);
        const std::optional<MatchedSections> result = matched(track);
        ASSERT_TRUE(result.has_value());
        ASSERT_EQ(result->tempos.size(), count);
        for (std::size_t i = 0; i < count; ++i) {
            EXPECT_NEAR(result->tempos[i], kPeriods[i] / kBeat * 10000.0, 1.0) << i;
        }
    }
}

TEST(SectionsTest, ASectionWithoutMarksOrSetByHandKeepsTheNextInStep) {
    Track unmarked = trackOf(plan(kPeriods, kBeats));
    unmarked.sections[1].beats = {};
    unmarked.marks[1] = {};
    expectInStep(unmarked);
    ASSERT_TRUE(matched(unmarked).has_value());
    EXPECT_EQ(matched(unmarked)->apart[1], 0.0);

    // Set by hand, 0.5% off: the other sections do not move for it.
    Track kept = trackOf(plan(kPeriods, kBeats));
    kept.sections[1].kept = true;
    kept.sections[1].tempo = 10650;
    kept.marks[1] = {};
    expectInStep(kept);
    ASSERT_TRUE(matched(kept).has_value());
    EXPECT_NEAR(matched(kept)->tempos[1], 10600, 2);
}

TEST(SectionsTest, TheLastSectionWithoutBeatsKeepsItsTempoAndSoDoThoseBeforeTheFirstWithBeats) {
    Track track = trackOf(plan(kPeriods, kBeats));
    track.sections[0].beats = {};
    track.sections[0].tempo = 9000;
    track.marks[0] = {};
    track.sections[3].kept = true;
    track.sections[3].tempo = 12345;
    track.marks[3] = {};

    const std::optional<MatchedSections> result = matched(track);

    ASSERT_TRUE(result.has_value());
    EXPECT_EQ(result->tempos[0], 9000u);
    EXPECT_EQ(result->tempos[3], 12345u);
    EXPECT_LT(largest(distances(track, *result)), 0.005);
}

// Each section placed only from where the one before ends would leave a mark 65 ms off.
TEST(SectionsTest, AllSectionsArePlacedTogether) {
    // 32 beats each, marked at both ends and near one, every tap 30 ms early or late.
    const Track track{
        {sectionOf({1.97, 3.97, 16.03}, 0.5, 16.03), sectionOf({0.0, 2.06, 16.9}, 0.53, 16.9),
         sectionOf({0.0, 2.06, 16.0}, 0.5, 16.0)},
        {{1.97, 3.97, 16.03}, {0.0, 2.06, 16.9}, {0.0, 2.06, 16.0}},
    };

    const std::optional<MatchedSections> result = matched(track);

    ASSERT_TRUE(result.has_value());
    EXPECT_LT(largest(distances(track, *result)), 0.05);
}

TEST(SectionsTest, WhatIsAboutInPlaceAlreadyIsLeftAsItIs) {
    Track track = trackOf(plan(kPeriods, kBeats));
    const std::optional<MatchedSections> once = matched(track);
    ASSERT_TRUE(once.has_value());

    // 0.01% and 2 ms from the best.
    std::vector<std::uint32_t> tempos = once->tempos;
    ++tempos[1];
    for (std::size_t i = 0; i < track.sections.size(); ++i) {
        track.sections[i].tempo = tempos[i];
    }
    const std::optional<MatchedSections> again = matched(track, once->start + 0.002);

    ASSERT_TRUE(again.has_value());
    EXPECT_EQ(again->tempos, tempos);
    EXPECT_EQ(again->start, once->start + 0.002);
}

TEST(SectionsTest, WithTappedMarksTheSectionsDoNotDriftHoweverTheyAreCounted) {
    constexpr double kTap = 0.03;
    double last = 0.0;
    double any = 0.0;
    std::mt19937 random(7);
    std::uniform_real_distribution<double> off(-kTap, kTap);
    std::uniform_int_distribution<int> half(4, 12);
    std::uniform_int_distribution<int> coin(0, 1);
    std::uniform_int_distribution<int> octave(-1, 1);
    for (std::uint32_t seed = 1; seed <= 100; ++seed) {
        const std::size_t count = 2 + seed % 3;
        Track track;
        std::vector<std::vector<double>> places;  ///< Of each mark, the line that the count gives it.
        double period = kBeat;                    ///< Of the player.
        double done = 10.0;                       ///< Beats of the reference up to this section.
        double startOff = 0.0;
        for (std::size_t i = 0; i < count; ++i) {
            const double counted = std::exp2(octave(random));  // of the beats of the player in one of the section
            const int beats = 2 * half(random) + 1;
            const double own = period * counted;
            const bool followed = i + 1 < count;
            const double endOff = followed ? off(random) : 0.0;
            std::vector<double> marks;
            std::vector<double> lines;
            for (const int beat : {i == 0 ? 4 : 0, i == 0 ? 8 : 4, beats}) {
                const bool split = (beat == 0) || (beat == beats && followed);
                const double error = split ? (beat == 0 ? startOff : endOff) : off(random);
                marks.push_back(own * beat + error - startOff);
                lines.push_back(kFirst + kBeat * (done + counted * beat));
            }
            std::sort(marks.begin(), marks.end());
            std::sort(lines.begin(), lines.end());
            track.sections.push_back(sectionOf(marks, own, own * beats + endOff - startOff));
            track.marks.push_back(marks);
            places.push_back(lines);
            done += counted * beats;
            startOff = endOff;
            period *= coin(random) == 1 ? 1.06 : 1.0 / 1.06;
        }

        const std::optional<MatchedSections> result = matched(track);

        ASSERT_TRUE(result.has_value()) << seed;
        double at = result->start;
        for (std::size_t i = 0; i < count; ++i) {
            const double slope = 10000.0 / result->tempos[i];
            for (std::size_t k = 0; k < track.marks[i].size(); ++k) {
                const double distance = std::fabs(at + track.marks[i][k] * slope - places[i][k]);
                any = std::max(any, distance);
                if (i + 1 == count && k + 1 == track.marks[i].size()) {
                    last = std::max(last, distance);
                }
            }
            at += track.sections[i].length * slope;
        }
    }
    EXPECT_LT(last, 0.03);
    EXPECT_LT(any, 0.07);
}

constexpr double kSlowBeat = 0.9;  ///< Of a reference that the player is counted twice as fast as.

/// 9 beats of 0.45 s, then 20 of 0.477 s.
[[nodiscard]] std::vector<Section> twiceAsFast() {
    return {sectionOf({0.0, 1.8, 4.05}, 0.45, 4.05), sectionOf({0.0, 1.908, 9.54}, 0.477, 9.54)};
}

/// The same, the second section counted by every second beat, then 16 beats of 0.45 s.
[[nodiscard]] std::vector<Section> twiceThenOnce() {
    return {twiceAsFast()[0], sectionOf({0.0, 1.908, 9.54}, 0.954, 9.54), sectionOf({0.0, 1.8, 7.2}, 0.45, 7.2)};
}

/// Against the slow reference, from near its tenth line.
[[nodiscard]] std::optional<MatchedSections> matchedSlow(const std::vector<Section>& sections,
                                                         double start = kFirst + 10 * kSlowBeat + 0.05) {
    Beats theirs = reference();
    theirs.grids[0].period = kSlowBeat;
    for (Beat& beat : theirs.grids[0].beats) {
        beat.time = kFirst + kSlowBeat * beat.count;
    }
    return matchSections({theirs, 10000, 0.0}, sections, start);
}

/// The tempos are `tempos`, each mark of a free section is within 5 ms of its place, and a second match changes
/// nothing.
void expectCountGoesOn(std::vector<Section> sections, const std::vector<std::uint32_t>& tempos) {
    const std::optional<MatchedSections> once = matchedSlow(sections);
    ASSERT_TRUE(once.has_value());
    EXPECT_EQ(once->tempos, tempos);
    EXPECT_LT(largest(once->apart), 0.005);

    for (std::size_t i = 0; i < sections.size(); ++i) {
        sections[i].tempo = once->tempos[i];
    }
    const std::optional<MatchedSections> twice = matchedSlow(sections, once->start);
    ASSERT_TRUE(twice.has_value());
    EXPECT_EQ(twice->tempos, once->tempos);
    EXPECT_EQ(twice->start, once->start);
}

TEST(SectionsTest, TheCountGoesOnAfterAnOddNumberOfBeatsCountedTwiceAsFast) {
    expectCountGoesOn(twiceAsFast(), {10000, 10600});
    expectCountGoesOn(twiceThenOnce(), {10000, 10600, 10000});

    std::vector<Section> kept = twiceThenOnce();
    kept[1].kept = true;
    kept[1].tempo = 10650;
    expectCountGoesOn(kept, {10000, 10600, 10000});

    // And after the last section with beats.
    std::vector<Section> ends = twiceThenOnce();
    ends[1].beats = {};
    ends[1].tempo = 10650;
    ends[2].beats = {};
    expectCountGoesOn(ends, {10000, 10600, 10000});
}

TEST(SectionsTest, ASectionSetByHandEndsOnAHalfBeatAfterOneCountedTwiceAsFast) {
    // 9 beats of 0.45 s three times: each is four and a half beats of the reference.
    std::vector<Section> sections{twiceAsFast()[0], twiceAsFast()[0], twiceAsFast()[0]};
    sections[1].kept = true;

    expectCountGoesOn(sections, {10000, 10000, 10000});
}

TEST(SectionsTest, AMarkHalfABeatOfItsSectionFromItsPlaceIsNotSure) {
    std::vector<Section> sections = twiceAsFast();
    sections[0].beats.grids[0].beats[1].time += 0.25;  // over half of its 0.45 s, under 0.3 s

    EXPECT_FALSE(matchedSlow(sections).has_value());
}

TEST(SectionsTest, AReferenceWithSectionsIsOneGridAsHeard) {
    // Heard 0.5 s apart, then 0.53: the second section is recorded slower and played at 106%.
    Track theirs = trackOf(plan({0.5, 0.53 * 1.06}, {32, 40}));
    theirs.sections[1].tempo = 10600;
    const Beats one = asOne(theirs.sections);
    ASSERT_EQ(one.grids.size(), 1u);
    ASSERT_EQ(one.grids[0].beats.size(), 5u);
    EXPECT_EQ(one.grids[0].beats.front().count, 0.0);
    EXPECT_NEAR(one.grids[0].beats[2].count, 28.0, 1e-9);  // the split, which both sections have, once
    EXPECT_NEAR(one.grids[0].beats.back().count, 68.0, 1e-9);

    const Track track = trackOf(plan({0.49, 0.55}, {32, 24}));
    const std::optional<MatchedSections> result = matchSections({one, 10000, 3.0}, track.sections, 3.0 + 0.1);

    ASSERT_TRUE(result.has_value());
    const auto offReference = [](double time) {
        const double beat = time - 3.0;
        const double split = 32 * 0.5;
        return beat < split ? std::fabs(beat - 0.5 * std::round(beat / 0.5))
                            : std::fabs(beat - split - 0.53 * std::round((beat - split) / 0.53));
    };
    double at = result->start;
    for (std::size_t i = 0; i < track.sections.size(); ++i) {
        const double slope = 10000.0 / result->tempos[i];
        for (const double time : track.marks[i]) {
            EXPECT_LT(offReference(at + time * slope), 0.02) << i << " " << time;
        }
        at += track.sections[i].length * slope;
    }
}

TEST(SectionsTest, OneSectionOfAReferenceKeepsItsGridsAtItsTempo) {
    Section section;
    section.beats = reference();
    section.beats.grids.push_back(section.beats.grids.front());
    section.length = 100.0;
    section.tempo = 12500;

    const Beats one = asOne({{section}});

    ASSERT_EQ(one.grids.size(), 2u);
    EXPECT_DOUBLE_EQ(one.grids[1].period, 0.4);
    EXPECT_DOUBLE_EQ(one.grids[1].first, 0.16);
    EXPECT_DOUBLE_EQ(one.grids[1].beats[5].time, (kFirst + 5 * kBeat) * 0.8);
}

TEST(SectionsTest, NoSectionStartsBeforeZero) {
    Track track = trackOf(plan(kPeriods, kBeats));
    track.sections[0].beats = {};
    track.marks[0] = {};  // 8 s before the anchor, dragged to where the first section would start before 0:00.

    const std::optional<MatchedSections> result = matched(track, -2.0);

    ASSERT_TRUE(result.has_value());
    EXPECT_GE(result->start, 0.0);
    EXPECT_LT(result->start, kBeat);
    EXPECT_LT(largest(distances(track, *result)), 0.005);
}

TEST(SectionsTest, NotSureChangesNothing) {
    const Track good = trackOf(plan(kPeriods, kBeats));

    Track unmarked = good;
    for (Section& section : unmarked.sections) {
        section.beats = {};
    }
    EXPECT_FALSE(matched(unmarked).has_value());

    // Without beats, it would have to be slower than 70% to end on a beat.
    Track tooShort = good;
    tooShort.sections[1].beats = {};
    tooShort.sections[1].length = 0.1;
    EXPECT_FALSE(matched(tooShort).has_value());

    // A mark 0.4 s from where the others of its section put it.
    Track wrong = good;
    wrong.sections[2].beats.grids[0].beats[1].time += 0.4;
    EXPECT_FALSE(matched(wrong).has_value());
}

TEST(SectionsTest, RefusesWhatNoTrackHas) {
    const Beats theirs = reference();
    Section section;
    section.length = 1.0;
    EXPECT_THROW(static_cast<void>(matchSections({theirs, 10000, 0.0}, {}, 0.0)), std::invalid_argument);
    EXPECT_THROW(static_cast<void>(asOne({})), std::invalid_argument);
    section.length = 0.0;
    EXPECT_THROW(static_cast<void>(asOne({{section}})), std::invalid_argument);
    section.length = 1.0;
    section.tempo = 6999;
    EXPECT_THROW(static_cast<void>(matchSections({theirs, 10000, 0.0}, {{section}}, 0.0)), std::invalid_argument);
}

}  // namespace
}  // namespace muffledduck::beat
