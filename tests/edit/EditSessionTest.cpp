#include "muffledduck/edit/EditSession.hpp"
#include "muffledduck/edit/Peaks.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <numbers>
#include <random>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace muffledduck::edit {
namespace {

class MemorySource final : public core::ISampleSource {
public:
    explicit MemorySource(std::vector<float> samples) : m_samples(std::move(samples)) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        if (first > m_samples.size() || out.size() > m_samples.size() - first) {
            throw std::out_of_range("read past the end");
        }
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

private:
    std::vector<float> m_samples;
};

/// No two neighbours alike, and no zero: a sample that moved or changed shows.
std::vector<float> noise(std::size_t numFrames) {
    std::mt19937 random(1);
    std::uniform_real_distribution<float> level(0.1f, 0.9f);
    std::vector<float> samples(numFrames);
    for (float& sample : samples) {
        sample = level(random);
    }
    return samples;
}

std::vector<float> readAll(core::ISampleSource& sound, std::size_t blockFrames = 65536) {
    std::vector<float> samples(static_cast<std::size_t>(sound.numFrames()));
    for (std::size_t first = 0; first < samples.size(); first += blockFrames) {
        sound.read(first, std::span<float>(samples).subspan(first, std::min(blockFrames, samples.size() - first)));
    }
    return samples;
}

/// The largest difference between two neighbours of [first, end).
float largestStep(const std::vector<float>& samples, std::size_t first, std::size_t end) {
    float largest = 0.0f;
    for (std::size_t n = first + 1; n < end; ++n) {
        largest = std::max(largest, std::fabs(samples[n] - samples[n - 1]));
    }
    return largest;
}

/// Every test runs at 48 kHz and at 44.1 kHz.
class EditSessionTest : public testing::TestWithParam<int> {
protected:
    const std::size_t m_rate = static_cast<std::size_t>(GetParam());
    const std::size_t m_h = GetParam() == 48000 ? 240 : 221;      ///< 5 ms.
    const std::size_t m_min = GetParam() == 48000 ? 2400 : 2205;  ///< 0.05 s.

    [[nodiscard]] EditSession sessionOf(std::vector<float> samples) const {
        return EditSession(std::make_unique<MemorySource>(std::move(samples)), static_cast<double>(m_rate));
    }
};

INSTANTIATE_TEST_SUITE_P(Rates, EditSessionTest, testing::Values(48000, 44100),
                         [](const testing::TestParamInfo<int>& rate) { return "Hz" + std::to_string(rate.param); });

TEST_P(EditSessionTest, StartsWithTheOriginal) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);
    EXPECT_EQ(session.minFrames(), m_min);
    EXPECT_EQ(session.numEdits(), 0u);
    EXPECT_EQ(readAll(session.sound()), original);
    EXPECT_FALSE(session.undo());
}

TEST_P(EditSessionTest, TrimKeepsTheSelectionAndFadesItsNewEnds) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);
    const std::size_t a = 1000;
    const std::size_t b = 20000;

    ASSERT_TRUE(session.apply(EditKind::Trim, {a, b}));

    const std::vector<float> result = readAll(session.sound());
    ASSERT_EQ(result.size(), b - a);
    for (std::size_t n = 0; n < result.size(); ++n) {
        const std::size_t fromEnd = result.size() - 1 - n;
        if (n < m_h) {
            ASSERT_FLOAT_EQ(result[n], original[a + n] * static_cast<float>(n) / static_cast<float>(m_h)) << n;
        } else if (fromEnd < m_h) {
            ASSERT_FLOAT_EQ(result[n], original[a + n] * static_cast<float>(fromEnd) / static_cast<float>(m_h)) << n;
        } else {
            ASSERT_EQ(result[n], original[a + n]) << n;
        }
    }
}

TEST_P(EditSessionTest, TrimHasNoFadeAtAnEndThatWasTheRecordings) {
    const std::vector<float> original = noise(m_rate);

    EditSession toTheEnd = sessionOf(original);
    ASSERT_TRUE(toTheEnd.apply(EditKind::Trim, {1000, m_rate}));
    const std::vector<float> end = readAll(toTheEnd.sound());
    ASSERT_EQ(end.size(), m_rate - 1000);
    EXPECT_EQ(end.front(), 0.0f);
    EXPECT_TRUE(std::equal(end.begin() + static_cast<std::ptrdiff_t>(m_h), end.end(),
                           original.begin() + static_cast<std::ptrdiff_t>(1000 + m_h)));

    EditSession fromTheStart = sessionOf(original);
    ASSERT_TRUE(fromTheStart.apply(EditKind::Trim, {0, 10000}));
    const std::vector<float> start = readAll(fromTheStart.sound());
    ASSERT_EQ(start.size(), 10000u);
    EXPECT_EQ(start.back(), 0.0f);
    EXPECT_TRUE(std::equal(start.begin(), start.end() - static_cast<std::ptrdiff_t>(m_h), original.begin()));
}

/// The expected blend of a cut of [a, b), k frames on each side of the joint.
void expectCut(const std::vector<float>& result, const std::vector<float>& original, std::size_t a, std::size_t b,
               std::size_t k) {
    ASSERT_EQ(result.size(), original.size() - (b - a));
    for (std::size_t n = 0; n < result.size(); ++n) {
        if (n < a - k) {
            ASSERT_EQ(result[n], original[n]) << n;
        } else if (n >= a + k) {
            ASSERT_EQ(result[n], original[n + b - a]) << n;
        } else {
            const double w = (static_cast<double>(n - (a - k)) + 0.5) / static_cast<double>(2 * k);
            ASSERT_NEAR(result[n], (1.0 - w) * original[n] + w * original[n + b - a], 1e-6) << n;
        }
    }
}

TEST_P(EditSessionTest, CutBlendsTheTwoSidesOfTheJoint) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);

    ASSERT_TRUE(session.apply(EditKind::Cut, {5000, 12000}));

    expectCut(readAll(session.sound()), original, 5000, 12000, m_h);
}

TEST_P(EditSessionTest, CutNearAnEndBlendsOverLess) {
    const std::vector<float> original = noise(m_rate);
    const std::size_t oneMs = m_rate / 1000;

    EditSession nearStart = sessionOf(original);
    ASSERT_TRUE(nearStart.apply(EditKind::Cut, {oneMs, 12000}));
    expectCut(readAll(nearStart.sound()), original, oneMs, 12000, oneMs);

    EditSession nearEnd = sessionOf(original);
    ASSERT_TRUE(nearEnd.apply(EditKind::Cut, {12000, m_rate - oneMs}));
    expectCut(readAll(nearEnd.sound()), original, 12000, m_rate - oneMs, oneMs);
}

TEST_P(EditSessionTest, CutAtTheStartFadesTheNewStartOnly) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);
    const std::size_t b = 7000;

    ASSERT_TRUE(session.apply(EditKind::Cut, {0, b}));

    const std::vector<float> result = readAll(session.sound());
    ASSERT_EQ(result.size(), m_rate - b);
    for (std::size_t n = 0; n < result.size(); ++n) {
        if (n < m_h) {
            ASSERT_FLOAT_EQ(result[n], original[b + n] * static_cast<float>(n) / static_cast<float>(m_h)) << n;
        } else {
            ASSERT_EQ(result[n], original[b + n]) << n;
        }
    }
}

TEST_P(EditSessionTest, CutAtTheEndFadesTheNewEndOnly) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);
    const std::size_t a = 7000;

    ASSERT_TRUE(session.apply(EditKind::Cut, {a, m_rate}));

    const std::vector<float> result = readAll(session.sound());
    ASSERT_EQ(result.size(), a);
    for (std::size_t n = 0; n < a; ++n) {
        if (a - 1 - n < m_h) {
            ASSERT_FLOAT_EQ(result[n], original[n] * static_cast<float>(a - 1 - n) / static_cast<float>(m_h)) << n;
        } else {
            ASSERT_EQ(result[n], original[n]) << n;
        }
    }
}

TEST_P(EditSessionTest, CutOfAToneMakesNoLargeStep) {
    std::vector<float> tone(m_rate);
    for (std::size_t n = 0; n < tone.size(); ++n) {
        tone[n] = static_cast<float>(
            std::sin(2.0 * std::numbers::pi * 440.0 * static_cast<double>(n) / static_cast<double>(m_rate)));
    }
    const float toneStep = largestStep(tone, 0, tone.size());
    EditSession session = sessionOf(tone);

    for (std::size_t i = 0; i < 200; ++i) {
        const std::size_t a = 1000 + i * 101;
        const std::size_t b = a + m_min + i * 37;
        ASSERT_TRUE(session.apply(EditKind::Cut, {a, b}));
        const std::vector<float> result = readAll(session.sound());
        ASSERT_LE(largestStep(result, a - m_h - 1, a + m_h + 1), 2.0f * toneStep) << "cut at " << a;
        ASSERT_TRUE(session.undo());
    }
}

TEST_P(EditSessionTest, FadeAtTheRecordingsEndsGoesFromSilenceToFullLevel) {
    const std::size_t length = 20001;  // odd: there is a sample exactly halfway
    for (const EditKind kind : {EditKind::FadeIn, EditKind::FadeOut}) {
        EditSession session = sessionOf(std::vector<float>(length, 1.0f));

        ASSERT_TRUE(session.apply(kind, {0, length}));

        std::vector<float> result = readAll(session.sound());
        ASSERT_EQ(result.size(), length);
        if (kind == EditKind::FadeOut) {
            std::reverse(result.begin(), result.end());
        }
        EXPECT_EQ(result.front(), 0.0f);
        EXPECT_NEAR(result[length / 2], 0.25f, 0.01f);
        EXPECT_EQ(result.back(), 1.0f);
        EXPECT_TRUE(std::is_sorted(result.begin(), result.end()));
    }
}

TEST_P(EditSessionTest, FadeFromOrToAnEndOfTheRecordingReachesSilenceThere) {
    const std::size_t length = 20000;

    EditSession in = sessionOf(std::vector<float>(m_rate, 1.0f));
    ASSERT_TRUE(in.apply(EditKind::FadeIn, {0, length}));
    const std::vector<float> start = readAll(in.sound());
    EXPECT_EQ(start.front(), 0.0f);
    EXPECT_EQ(start[length - 1], 1.0f);
    EXPECT_LT(largestStep(start, 0, start.size()), 0.001f);

    EditSession out = sessionOf(std::vector<float>(m_rate, 1.0f));
    ASSERT_TRUE(out.apply(EditKind::FadeOut, {m_rate - length, m_rate}));
    const std::vector<float> end = readAll(out.sound());
    EXPECT_EQ(end.back(), 0.0f);
    EXPECT_EQ(end[m_rate - length], 1.0f);
    EXPECT_LT(largestStep(end, 0, end.size()), 0.001f);
}

TEST_P(EditSessionTest, FadeChangesNothingOutsideItsSelection) {
    const std::vector<float> original = noise(m_rate);
    for (const EditKind kind : {EditKind::FadeIn, EditKind::FadeOut}) {
        EditSession session = sessionOf(original);

        ASSERT_TRUE(session.apply(kind, {5000, 12000}));

        const std::vector<float> result = readAll(session.sound());
        ASSERT_EQ(result.size(), original.size());
        for (std::size_t n = 0; n < result.size(); ++n) {
            if (n < 5000 || n >= 12000) {
                ASSERT_EQ(result[n], original[n]) << n;
            }
        }
    }
}

TEST_P(EditSessionTest, FadeInTheMiddleJoinsTheFullLevelWithoutAStep) {
    const std::size_t a = 5000;
    const float largestAllowed = 1.0f / static_cast<float>(m_h) + 0.01f;
    for (const std::size_t selected : {m_min, std::size_t{20000}}) {
        const std::size_t b = a + selected;
        for (const EditKind kind : {EditKind::FadeIn, EditKind::FadeOut}) {
            EditSession session = sessionOf(std::vector<float>(m_rate, 1.0f));

            ASSERT_TRUE(session.apply(kind, {a, b}));

            const std::vector<float> result = readAll(session.sound());
            const std::size_t joinFirst = kind == EditKind::FadeIn ? a - 1 : b - m_h - 1;
            EXPECT_LE(largestStep(result, joinFirst, joinFirst + m_h + 2), largestAllowed);
            EXPECT_EQ(result[kind == EditKind::FadeIn ? a : b - 1], 1.0f);
            EXPECT_EQ(result[kind == EditKind::FadeIn ? b - 1 : a], 1.0f);
            // The curve itself at the end of the join: (h / (length - 1))^2, a hair above 0.01 for the shortest.
            const float x = static_cast<float>(m_h) / static_cast<float>(selected - 1);
            const float quietest = *std::min_element(result.begin(), result.end());
            EXPECT_NEAR(quietest, x * x, 1e-6f);
            EXPECT_LE(quietest, 0.0101f);
        }
    }
}

TEST_P(EditSessionTest, ASecondFadeAddsToTheFirst) {
    EditSession session = sessionOf(std::vector<float>(m_rate, 1.0f));
    ASSERT_TRUE(session.apply(EditKind::FadeIn, {0, 20001}));
    const float once = readAll(session.sound())[10000];

    ASSERT_TRUE(session.apply(EditKind::FadeIn, {0, 20001}));

    EXPECT_FLOAT_EQ(readAll(session.sound())[10000], once * once);
}

/// Ten edits of a sound of 2 seconds, joints and fades overlapping.
std::vector<std::pair<EditKind, FrameRange>> tenEdits() {
    return {{EditKind::FadeIn, {0, 9000}},      {EditKind::Cut, {4000, 8000}},  {EditKind::FadeOut, {2000, 7000}},
            {EditKind::Cut, {4100, 7000}},      {EditKind::Trim, {100, 70000}}, {EditKind::Cut, {0, 3000}},
            {EditKind::FadeIn, {1000, 5000}},   {EditKind::Cut, {900, 4000}},   {EditKind::Cut, {40000, 60000}},
            {EditKind::FadeOut, {30000, 40000}}};
}

TEST_P(EditSessionTest, TenUndosGiveBackEachStep) {
    EditSession session = sessionOf(noise(2 * m_rate));
    std::vector<std::vector<float>> steps = {readAll(session.sound())};
    for (const auto& [kind, range] : tenEdits()) {
        ASSERT_TRUE(session.apply(kind, range));
        steps.push_back(readAll(session.sound()));
    }
    ASSERT_EQ(session.numEdits(), 10u);
    for (std::size_t edits = 0; edits <= 10; ++edits) {
        EXPECT_EQ(readAll(session.soundAfter(edits)), steps[edits]) << edits;
    }
    EXPECT_THROW(static_cast<void>(session.soundAfter(11)), std::out_of_range);

    for (std::size_t edits = 10; edits > 0; --edits) {
        ASSERT_TRUE(session.undo());
        EXPECT_EQ(session.numEdits(), edits - 1);
        EXPECT_EQ(readAll(session.sound()), steps[edits - 1]) << edits - 1;
    }
    EXPECT_FALSE(session.undo());
}

TEST_P(EditSessionTest, TheBlockSizeDoesNotChangeTheSamples) {
    EditSession session = sessionOf(noise(2 * m_rate));
    for (const auto& [kind, range] : tenEdits()) {
        ASSERT_TRUE(session.apply(kind, range));
    }
    const std::vector<float> expected = readAll(session.sound(), 65536);

    EXPECT_EQ(readAll(session.sound(), 1), expected);
    EXPECT_EQ(readAll(session.sound(), 77), expected);
}

TEST_P(EditSessionTest, ThousandCutsAtOnePlaceStayFast) {
    const std::size_t twoMinutes = 120 * m_rate;
    EditSession session = sessionOf(std::vector<float>(twoMinutes + 1000 * m_min, 0.5f));
    for (int i = 0; i < 1000; ++i) {
        ASSERT_TRUE(session.apply(EditKind::Cut, {m_rate, m_rate + m_min}));
    }

    const std::chrono::steady_clock::time_point start = std::chrono::steady_clock::now();
    const std::vector<float> peaks = peaksOf(session.sound(), 64);
    const std::chrono::steady_clock::duration taken = std::chrono::steady_clock::now() - start;

    EXPECT_EQ(session.sound().numFrames(), twoMinutes);
    EXPECT_EQ(peaks.size(), (twoMinutes + 63) / 64);
    EXPECT_LT(taken, std::chrono::seconds(2));
}

TEST_P(EditSessionTest, ARefusedEditChangesNothing) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);
    ASSERT_TRUE(session.apply(EditKind::FadeIn, {0, m_min}));
    const std::vector<float> before = readAll(session.sound());

    for (const EditKind kind : {EditKind::Trim, EditKind::Cut, EditKind::FadeIn, EditKind::FadeOut}) {
        EXPECT_FALSE(session.apply(kind, {0, m_rate + 1}));  // ends outside
        EXPECT_FALSE(session.apply(kind, {m_rate, m_rate + m_min}));
        EXPECT_FALSE(session.apply(kind, {5000, 4000}));            // backwards
        EXPECT_FALSE(session.apply(kind, {100, 100 + m_min - 1}));  // too short
    }
    EXPECT_FALSE(session.apply(EditKind::Trim, {0, m_rate}));             // everything
    EXPECT_FALSE(session.apply(EditKind::Cut, {0, m_rate}));              // nothing left
    EXPECT_FALSE(session.apply(EditKind::Cut, {0, m_rate - m_min + 1}));  // too little left

    EXPECT_EQ(session.numEdits(), 1u);
    EXPECT_EQ(readAll(session.sound()), before);
}

TEST_P(EditSessionTest, TheShortestSelectionAndRestAreAccepted) {
    EditSession session = sessionOf(noise(m_rate));
    EXPECT_TRUE(session.apply(EditKind::Cut, {0, m_rate - m_min}));
    EXPECT_EQ(session.sound().numFrames(), m_min);
    EXPECT_TRUE(session.apply(EditKind::FadeOut, {0, m_min}));
}

}  // namespace
}  // namespace muffledduck::edit
