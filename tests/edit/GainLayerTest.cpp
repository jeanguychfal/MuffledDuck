#include "muffledduck/edit/EditSession.hpp"
#include "muffledduck/edit/EditedSound.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <memory>
#include <numbers>
#include <random>
#include <span>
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
    std::mt19937 random(3);
    std::uniform_real_distribution<float> level(0.01f, 0.1f);
    std::vector<float> samples(numFrames);
    for (float& sample : samples) {
        sample = level(random);
    }
    return samples;
}

/// A tone of 0.1 that is at its peak at frame `peakAt`, or crosses zero there.
std::vector<float> tone(std::size_t numFrames, double hz, double rate, std::size_t peakAt, double phase = 0.0) {
    std::vector<float> samples(numFrames);
    for (std::size_t n = 0; n < numFrames; ++n) {
        const double t = (static_cast<double>(n) - static_cast<double>(peakAt)) / rate;
        samples[n] = static_cast<float>(0.1 * std::cos(2.0 * std::numbers::pi * hz * t + phase));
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

float largestStep(const std::vector<float>& samples) {
    float largest = 0.0f;
    for (std::size_t n = 1; n < samples.size(); ++n) {
        largest = std::max(largest, std::fabs(samples[n] - samples[n - 1]));
    }
    return largest;
}

double linear(float db) { return std::pow(10.0, static_cast<double>(db) / 20.0); }

/// The Volume edit of `gains`, with the range that spans them.
Edit volume(std::vector<Gain> gains) {
    Edit edit{EditKind::Volume, {}};
    if (!gains.empty()) {
        edit.range = {gains.front().range.first, gains.back().range.end};
    }
    edit.gains = std::move(gains);
    return edit;
}

/// Every test runs at 48 kHz and at 44.1 kHz.
class GainLayerTest : public testing::TestWithParam<int> {
protected:
    const std::size_t m_rate = static_cast<std::size_t>(GetParam());
    const std::size_t m_r = GetParam() == 48000 ? 480 : 441;  ///< 10 ms.

    [[nodiscard]] EditSession sessionOf(std::vector<float> samples) const {
        return EditSession(std::make_unique<MemorySource>(std::move(samples)), static_cast<double>(m_rate));
    }

    [[nodiscard]] std::vector<float> changed(const std::vector<float>& samples, std::vector<Gain> gains) const {
        EditSession session = sessionOf(samples);
        EXPECT_TRUE(session.apply(volume(std::move(gains))));
        return readAll(session.sound());
    }

    /// What the gains must make of `samples`, the ramps written out.
    [[nodiscard]] std::vector<float> expected(std::vector<float> samples, const std::vector<Gain>& gains) const {
        for (const Gain& gain : gains) {
            const std::size_t first = static_cast<std::size_t>(gain.range.first);
            const std::size_t end = static_cast<std::size_t>(gain.range.end);
            const double r = std::min(static_cast<double>(m_r), static_cast<double>(end - first) / 2.0);
            for (std::size_t n = first; n < end; ++n) {
                double u = 1.0;
                if (first > 0) {
                    u = std::min(u, (static_cast<double>(n - first) + 0.5) / r);
                }
                if (end < samples.size()) {
                    u = std::min(u, (static_cast<double>(end - 1 - n) + 0.5) / r);
                }
                const double factor = 1.0 + (linear(gain.db) - 1.0) * (0.5 - 0.5 * std::cos(std::numbers::pi * u));
                samples[n] = static_cast<float>(static_cast<double>(samples[n]) * factor);
            }
        }
        return samples;
    }
};

INSTANTIATE_TEST_SUITE_P(Rates, GainLayerTest, testing::Values(48000, 44100),
                         [](const testing::TestParamInfo<int>& rate) { return "Hz" + std::to_string(rate.param); });

void expectNear(const std::vector<float>& result, const std::vector<float>& wanted) {
    ASSERT_EQ(result.size(), wanted.size());
    for (std::size_t n = 0; n < result.size(); ++n) {
        ASSERT_NEAR(result[n], wanted[n], 1e-6) << n;
    }
}

TEST_P(GainLayerTest, ChangesItsRangesWithARampInsideEachEnd) {
    const std::vector<float> original = noise(m_rate);
    const std::vector<Gain> gains{{{1000, 9000}, 18.0f}, {{9000, 15000}, -30.0f}, {{20001, 30000}, 6.5f}};

    const std::vector<float> result = changed(original, gains);

    expectNear(result, expected(original, gains));
    // Outside the ranges, the samples are those of the recording (AC19).
    for (std::size_t n = 0; n < original.size(); ++n) {
        const bool inside = (n >= 1000 && n < 15000) || (n >= 20001 && n < 30000);
        if (!inside) {
            ASSERT_EQ(result[n], original[n]) << n;
        }
    }
    // In the middle of a range, the whole gain.
    EXPECT_FLOAT_EQ(result[5000], static_cast<float>(original[5000] * linear(18.0f)));
}

TEST_P(GainLayerTest, TheRampOfAShortRangeIsHalfOfIt) {
    const std::vector<float> original(m_rate, 0.05f);
    for (const std::size_t length : {std::size_t{1}, std::size_t{2}, std::size_t{3}, std::size_t{100}, std::size_t{101},
                                     m_r, 2 * m_r - 1, 2 * m_r, 2 * m_r + 1}) {
        SCOPED_TRACE(length);
        const std::vector<Gain> gains{{{1000, 1000 + length}, 12.0f}};
        expectNear(changed(original, gains), expected(original, gains));
    }
}

TEST_P(GainLayerTest, HasNoRampAtTheFirstAndLastFrameOfTheSound) {
    const std::vector<float> original = noise(m_rate);
    const float factor = static_cast<float>(linear(6.0f));

    const std::vector<float> start = changed(original, {{{0, 5000}, 6.0f}});
    EXPECT_FLOAT_EQ(start.front(), original.front() * factor);
    EXPECT_NE(start[4999], static_cast<float>(original[4999] * linear(6.0f)));
    expectNear(start, expected(original, {{{0, 5000}, 6.0f}}));

    const std::vector<float> end = changed(original, {{{m_rate - 5000, m_rate}, 6.0f}});
    EXPECT_FLOAT_EQ(end.back(), original.back() * factor);
    expectNear(end, expected(original, {{{m_rate - 5000, m_rate}, 6.0f}}));

    const std::vector<float> all = changed(original, {{{0, m_rate}, 6.0f}});
    for (std::size_t n = 0; n < original.size(); ++n) {
        ASSERT_FLOAT_EQ(all[n], original[n] * factor) << n;
    }
}

TEST_P(GainLayerTest, ATonesStepsStayThoseOfTheTone) {
    for (const double hz : {50.0, 110.0, 220.0, 440.0}) {
        for (const float db : {18.0f, -30.0f}) {
            // The start, then the end, of a range at a peak, at a trough and at a zero crossing.
            for (const std::size_t at : {std::size_t{5000}, std::size_t{14999}}) {
                for (const double phase : {0.0, std::numbers::pi, std::numbers::pi / 2.0}) {
                    SCOPED_TRACE(testing::Message() << hz << " Hz, " << db << " dB, at " << at << ", " << phase);
                    const std::vector<float> original = tone(m_rate, hz, static_cast<double>(m_rate), at, phase);
                    const double loudest = std::max(1.0, linear(db)) * static_cast<double>(largestStep(original));

                    // Two gains that touch: the seam dips back to the old volume without a step.
                    for (const std::vector<Gain>& gains : {std::vector<Gain>{{{5000, 15000}, db}},
                                                           std::vector<Gain>{{{1000, at}, db}, {{at, 20000}, db}}}) {
                        ASSERT_LE(largestStep(changed(original, gains)), 1.1 * loudest);
                    }
                }
            }
        }
    }
}

TEST_P(GainLayerTest, AnyOrderOfReadingGivesTheSameSamples) {
    const std::vector<float> original = noise(20000);
    std::vector<Gain> gains;
    for (std::size_t first = 100; first + 700 <= original.size(); first += 900) {
        gains.push_back({{first, first + 700}, first % 200 == 100 ? 9.0f : -9.0f});
    }
    EditSession session = sessionOf(original);
    ASSERT_TRUE(session.apply(volume(gains)));
    const std::vector<float> whole = readAll(session.sound());
    expectNear(whole, expected(original, gains));

    for (const std::size_t block : {std::size_t{1}, std::size_t{77}, std::size_t{1000}}) {
        EXPECT_EQ(readAll(session.sound(), block), whole) << block;
        std::vector<float> backwards(whole.size());
        for (std::size_t end = whole.size(); end > 0;) {
            const std::size_t first = end > block ? end - block : 0;
            session.sound().read(first, std::span<float>(backwards).subspan(first, end - first));
            end = first;
        }
        EXPECT_EQ(backwards, whole) << block;
    }
}

TEST_P(GainLayerTest, TwoVolumesOverTheSameFramesBothCount) {
    const std::vector<float> original = noise(m_rate);
    const std::vector<Gain> first{{{1000, 20000}, 12.0f}};
    const std::vector<Gain> second{{{5000, 30000}, -20.0f}};
    EditSession session = sessionOf(original);
    ASSERT_TRUE(session.apply(volume(first)));
    ASSERT_TRUE(session.apply(volume(second)));

    const std::vector<float> result = readAll(session.sound());

    expectNear(result, expected(expected(original, first), second));
    EXPECT_FLOAT_EQ(result[10000], static_cast<float>(original[10000] * linear(12.0f) * linear(-20.0f)));
    EXPECT_EQ(readAll(session.sound(), 77), result);
    ASSERT_TRUE(session.undo());
    expectNear(readAll(session.sound()), expected(original, first));
}

TEST_P(GainLayerTest, ChangesWhatACutHasLeft) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);
    ASSERT_TRUE(session.apply(EditKind::Cut, {10000, 20000}));
    const std::vector<float> cut = readAll(session.sound());
    const std::vector<Gain> gains{{{8000, 14000}, 9.0f}};  // over the joint
    ASSERT_TRUE(session.apply(volume(gains)));

    const std::vector<float> result = readAll(session.sound());

    expectNear(result, expected(cut, gains));
    EXPECT_FLOAT_EQ(result[12000], static_cast<float>(original[22000] * linear(9.0f)));
}

TEST_P(GainLayerTest, ChangesOneCopyOfARepeat) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);
    ASSERT_TRUE(session.apply(Edit{EditKind::Repeat, {10000, 20000}, 2, 12000}));
    const std::vector<float> repeated = readAll(session.sound());
    ASSERT_EQ(repeated.size(), original.size() + 24000);
    // The first copy, and past the end of the recording's own length.
    const std::vector<Gain> gains{{{22000, 32000}, -12.0f}, {{m_rate + 1000, m_rate + 9000}, 6.0f}};
    ASSERT_TRUE(session.apply(volume(gains)));

    const std::vector<float> result = readAll(session.sound());

    expectNear(result, expected(repeated, gains));
    EXPECT_FLOAT_EQ(result[27000], static_cast<float>(original[15000] * linear(-12.0f)));
    EXPECT_EQ(result[15000], original[15000]);  // the part itself
}

TEST_P(GainLayerTest, Takes8000Gains) {
    const std::vector<float> original = noise(8000 * 20);
    std::vector<Gain> gains;
    for (std::size_t i = 0; i < 8000; ++i) {
        gains.push_back({{20 * i + 5, 20 * i + 15}, 3.0f});
    }
    expectNear(changed(original, gains), expected(original, gains));
}

TEST_P(GainLayerTest, CountsItsFramesInTheSoundTheEditsBeforeItLeave) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);
    ASSERT_TRUE(session.apply(EditKind::Trim, {1000, 21000}));
    const std::vector<float> trimmed = readAll(session.sound());
    ASSERT_TRUE(session.apply(volume({{{0, 3000}, 6.0f}, {{10000, 20000}, -6.0f}})));
    // The end of the trimmed sound has no ramp: it is the last frame of the sound, not of the recording.
    expectNear(readAll(session.sound()), expected(trimmed, {{{0, 3000}, 6.0f}, {{10000, 20000}, -6.0f}}));

    ASSERT_TRUE(session.undo());
    EXPECT_EQ(readAll(session.sound()), trimmed);
    ASSERT_TRUE(session.undo());
    EXPECT_EQ(readAll(session.sound()), original);
}

TEST_P(GainLayerTest, ComesBackFromEditedSound) {
    const std::vector<float> original = noise(10000);
    const std::vector<Edit> edits{volume({{{100, 5000}, 6.0f}})};
    const std::unique_ptr<core::ISampleSource> sound =
        editedSound(std::make_unique<MemorySource>(original), static_cast<double>(m_rate), edits);
    expectNear(readAll(*sound), expected(original, edits.front().gains));
}

TEST_P(GainLayerTest, RefusesWhatItCannotDo) {
    EditSession session = sessionOf(noise(10000));
    const float nan = std::numeric_limits<float>::quiet_NaN();
    const std::vector<std::vector<Gain>> refused{
        {},
        {{{100, 100}, 3.0f}},                      // empty
        {{{200, 100}, 3.0f}},                      // reversed
        {{{100, 200}, 3.0f}, {{300, 300}, 3.0f}},  // the second one empty
        {{{9000, 10001}, 3.0f}},                   // past the end
        {{{300, 400}, 3.0f}, {{100, 200}, 3.0f}},  // out of order
        {{{100, 200}, 3.0f}, {{199, 300}, 3.0f}},  // overlapping
        {{{100, 900}, 3.0f}, {{200, 300}, 3.0f}},  // one inside another
        {{{100, 200}, 0.0f}},
        {{{100, 200}, 18.01f}},
        {{{100, 200}, -30.01f}},
        {{{100, 200}, nan}},
        {{{100, 200}, 3.0f}, {{300, 400}, 19.0f}},
    };
    for (std::size_t i = 0; i < refused.size(); ++i) {
        EXPECT_FALSE(session.apply(volume(refused[i]))) << i;
    }
    EXPECT_FALSE(session.apply(EditKind::Volume, {0, 10000}));  // no gains

    // The range of the edit is that of its gains.
    Edit wrong = volume({{{100, 200}, 3.0f}, {{300, 400}, 3.0f}});
    wrong.range = {99, 400};
    EXPECT_FALSE(session.apply(wrong));
    wrong.range = {100, 401};
    EXPECT_FALSE(session.apply(wrong));
    EXPECT_EQ(session.numEdits(), 0u);

    // At the limits: -30 and +18 dB, gains that touch, one frame, a range shorter than minFrames().
    EXPECT_TRUE(session.apply(volume({{{0, 1}, -30.0f}, {{1, 2}, 18.0f}, {{9999, 10000}, 3.0f}})));
    EXPECT_EQ(session.numEdits(), 1u);
}

TEST_P(GainLayerTest, Takes8000GainsForTheWholeTrack) {
    EditSession session = sessionOf(noise(20000));
    const auto gains = [](std::size_t count) {
        std::vector<Gain> list;
        for (std::size_t i = 0; i < count; ++i) {
            list.push_back({{2 * i, 2 * i + 1}, 1.0f});
        }
        return list;
    };
    EXPECT_FALSE(session.apply(volume(gains(8001))));
    ASSERT_TRUE(session.apply(volume(gains(5000))));
    ASSERT_TRUE(session.apply(EditKind::FadeIn, {0, 10000}));  // Another kind holds no gain.
    EXPECT_FALSE(session.apply(volume(gains(3001))));
    ASSERT_TRUE(session.apply(volume(gains(3000))));
    EXPECT_FALSE(session.apply(volume(gains(1))));

    ASSERT_TRUE(session.undo());  // The 3000 are free again.
    EXPECT_FALSE(session.apply(volume(gains(3001))));
    EXPECT_TRUE(session.apply(volume(gains(3000))));
    ASSERT_TRUE(session.undo());
    ASSERT_TRUE(session.undo());
    ASSERT_TRUE(session.undo());
    EXPECT_TRUE(session.apply(volume(gains(8000))));
}

}  // namespace
}  // namespace muffledduck::edit
