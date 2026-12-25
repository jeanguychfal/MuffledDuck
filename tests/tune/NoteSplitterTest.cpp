#include "NoteSplitter.hpp"

#include <gtest/gtest.h>

#include <cmath>
#include <numbers>
#include <vector>

namespace {

using muffledduck::tune::appendNotes;
using muffledduck::tune::Note;
using muffledduck::tune::Phrase;

constexpr std::uint32_t kRate = 48000;

/// Marks and their pitches, made piece by piece. With marks 10 ms apart, each is one value of the splitter.
struct Line {
    std::vector<double> marks;
    std::vector<float> pitches;
    double next = 1000.0;

    Line& add(std::size_t count, double midi, double seconds = 0.010) {
        for (std::size_t i = 0; i < count; ++i) {
            marks.push_back(next);
            pitches.push_back(static_cast<float>(midi));
            next += seconds * kRate;
        }
        return *this;
    }

    [[nodiscard]] std::vector<Note> split() const {
        std::vector<Note> notes;
        appendNotes(marks, pitches, {0, static_cast<std::uint32_t>(marks.size())}, kRate, notes);
        return notes;
    }
};

/// Each mark is in exactly one note, in order, and every note but the first is joined.
void expectCovers(const std::vector<Note>& notes, std::uint32_t first, std::uint32_t end) {
    ASSERT_FALSE(notes.empty());
    std::uint32_t next = first;
    for (std::size_t i = 0; i < notes.size(); ++i) {
        EXPECT_EQ(notes[i].firstMark, next) << i;
        EXPECT_GT(notes[i].endMark, notes[i].firstMark) << i;
        EXPECT_EQ(notes[i].joined, i > 0) << i;
        next = notes[i].endMark;
    }
    EXPECT_EQ(next, end);
}

TEST(NoteSplitter, GivesOneNoteForOnePitch) {
    const Line line = Line{}.add(50, 57.3);
    const std::vector<Note> notes = line.split();
    ASSERT_EQ(notes.size(), 1u);
    expectCovers(notes, 0, 50);
    EXPECT_NEAR(notes[0].midi, 57.3, 1e-5);
}

TEST(NoteSplitter, CutsWhereThePitchSteps) {
    const std::vector<Note> notes = Line{}.add(30, 60.0).add(30, 62.0).add(40, 59.0).split();
    ASSERT_EQ(notes.size(), 3u);
    expectCovers(notes, 0, 100);
    EXPECT_EQ(notes[1].firstMark, 30u);
    EXPECT_EQ(notes[2].firstMark, 60u);
    EXPECT_NEAR(notes[0].midi, 60.0, 1e-5);
    EXPECT_NEAR(notes[1].midi, 62.0, 1e-5);
    EXPECT_NEAR(notes[2].midi, 59.0, 1e-5);
}

TEST(NoteSplitter, TakesOnlyTheMarksOfThePhraseAndAddsToTheNotesThere) {
    Line line = Line{}.add(30, 40.0).add(30, 60.0).add(30, 62.0).add(30, 40.0);
    std::vector<Note> notes{{0, 30, 40.0, false}};
    appendNotes(line.marks, line.pitches, {30, 90}, kRate, notes);
    ASSERT_EQ(notes.size(), 3u);
    EXPECT_EQ(notes[1].firstMark, 30u);
    EXPECT_FALSE(notes[1].joined);
    EXPECT_EQ(notes[2].firstMark, 60u);
    EXPECT_EQ(notes[2].endMark, 90u);
    EXPECT_TRUE(notes[2].joined);
    EXPECT_NEAR(notes[1].midi, 60.0, 1e-5);
    EXPECT_NEAR(notes[2].midi, 62.0, 1e-5);
}

/// A cut costs 6 semitones squared, over values 10 ms apart. Two halves of 0.3 s, d apart, save 15 d squared.
TEST(NoteSplitter, PaysSixForACut) {
    EXPECT_EQ(Line{}.add(30, 60.0).add(30, 60.62).split().size(), 1u);
    EXPECT_EQ(Line{}.add(30, 60.0).add(30, 60.65).split().size(), 2u);
}

/// The pitch is read every 10 ms, not at every mark: with marks 1 ms apart the same sound gives the same notes.
TEST(NoteSplitter, ReadsThePitchEveryTenMilliseconds) {
    EXPECT_EQ(Line{}.add(300, 60.0, 0.001).add(300, 60.62, 0.001).split().size(), 1u);
    const std::vector<Note> notes = Line{}.add(300, 60.0, 0.001).add(300, 60.65, 0.001).split();
    ASSERT_EQ(notes.size(), 2u);
    EXPECT_NEAR(static_cast<double>(notes[1].firstMark), 300.0, 10.0);
}

TEST(NoteSplitter, MakesOneNoteOfTwoLessThanFourTenthsApart) {
    // Long enough for a cut to be paid: 100 d squared.
    const std::vector<Note> close = Line{}.add(200, 60.0).add(200, 60.38).split();
    ASSERT_EQ(close.size(), 1u);
    expectCovers(close, 0, 400);
    EXPECT_EQ(Line{}.add(200, 60.0).add(200, 60.42).split().size(), 2u);
}

TEST(NoteSplitter, JoinsAPieceShorterThanSixtyMillisecondsToTheNearerNeighbour) {
    const std::vector<Note> later = Line{}.add(60, 60.0).add(5, 63.0).add(60, 65.0).split();
    ASSERT_EQ(later.size(), 2u);
    expectCovers(later, 0, 125);
    EXPECT_EQ(later[1].firstMark, 60u);
    const std::vector<Note> earlier = Line{}.add(60, 60.0).add(5, 62.0).add(60, 65.0).split();
    ASSERT_EQ(earlier.size(), 2u);
    EXPECT_EQ(earlier[1].firstMark, 65u);
    EXPECT_EQ(Line{}.add(60, 60.0).add(6, 63.0).add(60, 65.0).split().size(), 3u);
}

TEST(NoteSplitter, LeavesAShortNoteThatHasNoNeighbour) {
    const std::vector<Note> notes = Line{}.add(3, 60.0).split();
    ASSERT_EQ(notes.size(), 1u);
    expectCovers(notes, 0, 3);
    EXPECT_NEAR(notes[0].midi, 60.0, 1e-5);
}

TEST(NoteSplitter, ReadsThePitchWithoutSixtyMillisecondsAtBothEndsOfANoteOverAQuarterSecond) {
    // 0.31 s: the first and last 50 ms, 1 semitone low, are too little to be notes and are left out of the pitch.
    const std::vector<Note> longer = Line{}.add(5, 59.0).add(22, 60.0).add(5, 59.0).split();
    ASSERT_EQ(longer.size(), 1u);
    EXPECT_NEAR(longer[0].midi, 60.0, 1e-5);
    // 0.23 s: everything counts.
    const std::vector<Note> shorter = Line{}.add(5, 59.0).add(14, 60.0).add(5, 59.0).split();
    ASSERT_EQ(shorter.size(), 1u);
    EXPECT_NEAR(shorter[0].midi, (14 * 60.0 + 10 * 59.0) / 24, 1e-5);
}

TEST(NoteSplitter, LeavesOutOfThePitchWhatIsMoreThanOneAndAHalfSemitonesFromTheMedian) {
    const std::vector<Note> notes = Line{}.add(20, 60.0).add(3, 65.0).add(20, 60.0).split();
    ASSERT_EQ(notes.size(), 1u);
    EXPECT_NEAR(notes[0].midi, 60.0, 1e-5);
    const std::vector<Note> near = Line{}.add(20, 60.0).add(1, 61.4).add(20, 60.0).split();
    ASSERT_EQ(near.size(), 1u);
    EXPECT_NEAR(near[0].midi, 60.0 + 1.4 / 29, 1e-3);  // 29 values once 60 ms are off both ends
}

TEST(NoteSplitter, TakesTheMedianAndNotTheMeanForWhatIsNear) {
    // The mean of all is 61.7 semitones, with nothing within 1.5 of it.
    const std::vector<Note> notes = Line{}.add(20, 60.0).add(5, 75.0).add(20, 60.0).split();
    ASSERT_EQ(notes.size(), 1u);
    EXPECT_NEAR(notes[0].midi, 60.0, 1e-5);
}

TEST(NoteSplitter, WeighsEachPitchByTheLengthOfItsPeriod) {
    // 0.3 s of periods of 10 ms, then 0.12 s of periods of 2 ms: after the ends, 0.24 s at 60 and 0.06 s at 60.3.
    const std::vector<Note> notes = Line{}.add(30, 60.0).add(60, 60.3, 0.002).split();
    ASSERT_EQ(notes.size(), 1u);
    EXPECT_NEAR(notes[0].midi, 60.0 + 0.3 * 0.06 / 0.30, 0.005);
}

TEST(NoteSplitter, WeighsTheMedianByTheLengthOfEachPeriod) {
    // 0.18 s at 60 in 18 marks, then 50 ms at 62 in 25 marks: most marks are at 62, most of the time is at 60.
    const std::vector<Note> notes = Line{}.add(18, 60.0).add(25, 62.0, 0.002).split();
    ASSERT_EQ(notes.size(), 1u);
    EXPECT_NEAR(notes[0].midi, 60.0, 1e-5);
}

TEST(NoteSplitter, MergesCloseNeighboursBeforeItJoinsAShortPiece) {
    // The short piece at 62 is 1.62 from 60.38 and 1.7 from 63.7. But 60 and 60.38 are first one note, at 60.09, which
    // is 1.91 away: the short piece joins the note after it.
    const std::vector<Note> notes = Line{}.add(200, 60.0).add(60, 60.38).add(5, 62.0).add(60, 63.7).split();
    ASSERT_EQ(notes.size(), 2u);
    expectCovers(notes, 0, 325);
    EXPECT_EQ(notes[1].firstMark, 260u);
}

TEST(NoteSplitter, KeepsAVibratoInOneNote) {
    for (const double cents : {50.0, 100.0}) {
        for (const double hz : {4.5, 5.5, 7.0}) {
            Line line;
            for (std::size_t i = 0; i < 200; ++i) {
                line.add(1,
                         60.0 + cents / 100.0 * std::sin(2.0 * std::numbers::pi * hz * 0.01 * static_cast<double>(i)));
            }
            const std::vector<Note> notes = line.split();
            ASSERT_EQ(notes.size(), 1u) << cents << " cents, " << hz << " Hz";
            EXPECT_NEAR(notes[0].midi, 60.0, 0.1) << cents << " cents, " << hz << " Hz";
        }
    }
}

}  // namespace
