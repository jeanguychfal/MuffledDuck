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

/// Counts its reads, and throws past `mostReads`: a joint read again and again fails instead of running for hours.
class CountedSource final : public core::ISampleSource {
public:
    explicit CountedSource(std::vector<float> samples, std::size_t mostReads = std::numeric_limits<std::size_t>::max())
        : m_samples(std::move(samples)), m_mostReads(mostReads) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        if (first > m_samples.size() || out.size() > m_samples.size() - first) {
            throw std::out_of_range("read past the end");
        }
        if (++m_reads > m_mostReads) {
            throw std::runtime_error("too many reads");
        }
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

private:
    std::vector<float> m_samples;
    std::size_t m_mostReads = 0;
    std::size_t m_reads = 0;
};

/// Silence of any length, with no memory: for the limit of 31 minutes.
class LongSilence final : public core::ISampleSource {
public:
    explicit LongSilence(std::uint64_t numFrames) : m_numFrames(numFrames) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_numFrames; }

    void read(std::uint64_t, std::span<float> out) override { std::fill(out.begin(), out.end(), 0.0f); }

private:
    std::uint64_t m_numFrames = 0;
};

/// Throws at its first read, as a file that could not be read once.
class FailingOnceSource final : public core::ISampleSource {
public:
    explicit FailingOnceSource(std::vector<float> samples) : m_samples(std::move(samples)) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        if (!std::exchange(m_failed, true)) {
            throw std::runtime_error("not read");
        }
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

private:
    std::vector<float> m_samples;
    bool m_failed = false;
};

/// No two neighbours alike, and no zero: a sample that moved or changed shows.
std::vector<float> noise(std::size_t numFrames) {
    std::mt19937 random(2);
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

std::vector<float> readBackwards(core::ISampleSource& sound, std::size_t blockFrames) {
    std::vector<float> samples(static_cast<std::size_t>(sound.numFrames()));
    std::size_t end = samples.size();
    while (end > 0) {
        const std::size_t size = std::min(blockFrames, end);
        end -= size;
        sound.read(end, std::span<float>(samples).subspan(end, size));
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

Edit repeatOf(std::size_t first, std::size_t end, std::uint32_t copies, std::size_t every) {
    return Edit{EditKind::Repeat, {first, end}, copies, every};
}

/// Every test runs at 48 kHz and at 44.1 kHz.
class RepeatLayerTest : public testing::TestWithParam<int> {
protected:
    const std::size_t m_rate = static_cast<std::size_t>(GetParam());
    const std::size_t m_h = GetParam() == 48000 ? 240 : 221;      ///< 5 ms.
    const std::size_t m_min = GetParam() == 48000 ? 2400 : 2205;  ///< 0.05 s.

    [[nodiscard]] EditSession sessionOf(std::vector<float> samples) const {
        return EditSession(std::make_unique<CountedSource>(std::move(samples)), static_cast<double>(m_rate));
    }

    /// Repeats [first, end) of noise of `length` frames and checks every sample against the table of ADR 0016.
    void expectRepeat(std::size_t length, std::size_t first, std::size_t end, std::uint32_t copies,
                      std::size_t every) const {
        SCOPED_TRACE(testing::Message() << "length " << length << " part " << first << ".." << end << " copies "
                                        << copies << " every " << every);
        const std::vector<float> original = noise(length);
        EditSession session = sessionOf(original);
        ASSERT_TRUE(session.apply(repeatOf(first, end, copies, every)));
        ASSERT_EQ(session.sound().numFrames(), length + copies * every);

        const std::size_t partFrames = end - first;
        const std::size_t after = length - end;
        const std::size_t gap = every - partFrames;
        std::vector<float> expected(length + copies * every, 0.0f);
        std::vector<bool> exact(expected.size(), true);
        const auto put = [&expected, &exact](std::size_t n, double sample, bool isExact) {
            expected[n] = static_cast<float>(sample);
            exact[n] = isExact;
        };
        // Without joints: the sound up to the end of the part, the copies, then what follows.
        for (std::size_t n = 0; n < end; ++n) {
            put(n, original[n], true);
        }
        for (std::size_t k = 1; k <= copies; ++k) {
            for (std::size_t i = 0; i < partFrames; ++i) {
                put(first + k * every + i, original[first + i], true);
            }
        }
        for (std::size_t n = end; n < length; ++n) {
            put(n + copies * every, original[n], true);
        }
        // At each joint, with d from the start of the copy: out(d) goes on from the part, in(d) leads to the copy.
        const std::int64_t h = static_cast<std::int64_t>(m_h);
        const std::int64_t g = static_cast<std::int64_t>(gap);
        const std::int64_t a = std::min(h, static_cast<std::int64_t>(after));
        const std::int64_t b = std::min(h, static_cast<std::int64_t>(first));
        const std::int64_t shared = a + b - g;  // n
        const auto out = [&original, end, g](std::int64_t d) {
            return static_cast<double>(original[static_cast<std::size_t>(static_cast<std::int64_t>(end) + g + d)]);
        };
        const auto in = [&original, first](std::int64_t d) {
            return static_cast<double>(original[static_cast<std::size_t>(static_cast<std::int64_t>(first) + d)]);
        };
        for (std::size_t k = 1; k <= copies; ++k) {
            const std::int64_t joint = static_cast<std::int64_t>(first + k * every);
            const auto at = [joint](std::int64_t d) { return static_cast<std::size_t>(joint + d); };
            if (first == 0) {
                const std::int64_t e = std::min<std::int64_t>(a - g, 0);
                for (std::int64_t d = e - h; d < e; ++d) {
                    put(at(d), out(d) * (static_cast<double>(e - d) - 0.5) / static_cast<double>(h), false);
                }
            } else if (shared >= h) {
                for (std::int64_t d = -g; d < -b; ++d) {
                    put(at(d), out(d), true);
                }
                for (std::int64_t d = -b; d < a - g; ++d) {
                    const double w = (static_cast<double>(d + b) + 0.5) / static_cast<double>(shared);
                    put(at(d), (1.0 - w) * out(d) + w * in(d), false);
                }
                for (std::int64_t d = a - g; d < 0; ++d) {
                    put(at(d), in(d), true);
                }
            } else {
                for (std::int64_t d = a - g - h; d < a - g; ++d) {
                    put(at(d), out(d) * (static_cast<double>(a - g - d) - 0.5) / static_cast<double>(h), false);
                }
                for (std::int64_t d = -b; d < h - b; ++d) {
                    const double faded = in(d) * (static_cast<double>(d + b) + 0.5) / static_cast<double>(h);
                    const bool both = d < a - g;
                    put(at(d), both ? static_cast<double>(expected[at(d)]) + faded : faded, false);
                }
            }
        }

        const std::vector<float> result = readAll(session.sound());
        for (std::size_t n = 0; n < result.size(); ++n) {
            if (exact[n]) {
                ASSERT_EQ(result[n], expected[n]) << n;
            } else {
                ASSERT_NEAR(result[n], expected[n], 1e-6) << n;
            }
        }
        for (const std::size_t blockFrames : {std::size_t{1}, std::size_t{77}, std::size_t{1000}}) {
            EditSession again = sessionOf(original);
            ASSERT_TRUE(again.apply(repeatOf(first, end, copies, every)));
            ASSERT_TRUE(readAll(again.sound(), blockFrames) == result) << "blocks of " << blockFrames;
            EditSession backwards = sessionOf(original);
            ASSERT_TRUE(backwards.apply(repeatOf(first, end, copies, every)));
            ASSERT_TRUE(readBackwards(backwards.sound(), blockFrames) == result) << "backwards, " << blockFrames;
        }
    }
};

INSTANTIATE_TEST_SUITE_P(Rates, RepeatLayerTest, testing::Values(48000, 44100),
                         [](const testing::TestParamInfo<int>& rate) { return "Hz" + std::to_string(rate.param); });

TEST_P(RepeatLayerTest, CopiesWithoutAGapAreBlendedAtEachJoint) {
    expectRepeat(20000, 5000, 9000, 3, 4000);
    expectRepeat(20000, m_h, m_h + 4000, 2, 4000);  // the first place with enough before the part
}

TEST_P(RepeatLayerTest, TheBlendIsShorterNearTheEndOfTheSound) {
    expectRepeat(20000, 16000, 20000, 2, 4000);
    expectRepeat(20000, 15900, 19900, 2, 4000);
}

TEST_P(RepeatLayerTest, ACopyOfTheStartStartsAsTheSoundStarts) {
    expectRepeat(20000, 0, 4000, 3, 4000);
    expectRepeat(20000, m_h - 1, m_h + 3999, 2, 4000);
}

TEST_P(RepeatLayerTest, ThePartCanBeTheWholeSound) {
    expectRepeat(5000, 0, 5000, 2, 5000);
    expectRepeat(5000, 0, 5000, 2, 6000);
}

TEST_P(RepeatLayerTest, AGapIsSilenceBetweenWhatFollowsAndWhatPrecedes) { expectRepeat(20000, 5000, 9000, 3, 7000); }

TEST_P(RepeatLayerTest, AShortGapIsBlendedOrFaded) {
    expectRepeat(20000, 5000, 9000, 2, 4101);                // a gap of 101 frames: a blend
    expectRepeat(20000, 5000, 9000, 2, 4000 + 2 * m_h - 1);  // the two fades overlap by one frame
    expectRepeat(20000, 5000, 9000, 2, 4000 + 2 * m_h);      // and no longer
    expectRepeat(20000, 5000, 9000, 2, 4001);                // a gap of one frame
    expectRepeat(20000, 5000, 9000, 2, 4000 + m_h);          // n = h: the longest gap that is blended
    expectRepeat(20000, 5000, 9000, 2, 4001 + m_h);          // n = h - 1
    expectRepeat(20000, 50, 4050, 2, 4101);                  // little before the part
    expectRepeat(20000, 49, 4049, 2, 4101);
    expectRepeat(20000, 15950, 19950, 2, 4101);  // little after it
    expectRepeat(20000, 15951, 19951, 2, 4101);
}

TEST_P(RepeatLayerTest, APartThatStartsInTheFirstFiveMillisecondsIsFadedIn) {
    expectRepeat(20000, 1, 4001, 2, 4000);              // n = h + 1: blended
    expectRepeat(20000, 25, 4025, 2, 4025);             // n = h
    expectRepeat(20000, 25, 4025, 2, 4026);             // n = h - 1
    expectRepeat(20000, 25, 4025, 2, 4000 + m_h + 24);  // n = 1
    expectRepeat(20000, 25, 4025, 2, 4000 + m_h + 25);  // n = 0: the two fades are apart
    expectRepeat(4025, 25, 4025, 2, 4000);              // nothing after the part
    expectRepeat(20000, 0, 4000, 2, 4001);              // from frame 0, a gap shorter than what follows
}

TEST_P(RepeatLayerTest, AGapNearAnEndOfTheSound) {
    expectRepeat(20000, m_h, m_h + 4000, 2, 7000);
    expectRepeat(20000, m_h - 1, m_h + 3999, 2, 7000);
    expectRepeat(20000, 16000 - m_h, 20000 - m_h, 2, 7000);
    expectRepeat(20000, 16001 - m_h, 20001 - m_h, 2, 7000);
}

TEST_P(RepeatLayerTest, TheTimeBetweenTheEdgesIsExactSilence) {
    EditSession session = sessionOf(noise(20000));
    ASSERT_TRUE(session.apply(repeatOf(5000, 9000, 1, 7000)));

    const std::vector<float> result = readAll(session.sound());

    for (std::size_t n = 9000 + m_h; n < 12000 - m_h; ++n) {
        ASSERT_EQ(result[n], 0.0f) << n;
    }
}

TEST_P(RepeatLayerTest, ASteadyToneOfWholePeriodsHasNoStep) {
    std::vector<float> tone(20000);
    for (std::size_t n = 0; n < tone.size(); ++n) {
        tone[n] = static_cast<float>(std::sin(2.0 * std::numbers::pi * static_cast<double>(n % 100) / 100.0));
    }
    const float allowed = 1.1f * largestStep(tone);
    struct Case {
        std::size_t first;
        std::size_t end;
        std::size_t every;
    };
    const std::vector<Case> cases = {{5000, 9000, 4000}, {0, 4000, 4000}, {100, 4100, 4000}, {16000, 20000, 4000},
                                     {5000, 9000, 7000}, {0, 4000, 7000}, {100, 4100, 7000}, {16000, 20000, 7000}};
    for (const Case& repeat : cases) {
        EditSession session = sessionOf(tone);
        ASSERT_TRUE(session.apply(repeatOf(repeat.first, repeat.end, 3, repeat.every)));
        EXPECT_LE(largestStep(readAll(session.sound())), allowed) << repeat.first << " every " << repeat.every;
    }
}

/// The joint falls on a peak of the tone. The part is whole periods, or half a period more: then the two sides of a
/// joint are opposed.
TEST_P(RepeatLayerTest, NoJointStepsMoreThanATone) {
    const double period = static_cast<double>(m_rate) / 220.0;
    const std::vector<std::size_t> gaps = {0, 1, 2, 4, 20, 48, 96, m_h - 1, m_h, 2 * m_h - 1, 2 * m_h, 7000};
    const std::vector<std::size_t> firsts = {0, 1, 25, 125, m_h - 1, m_h};
    const std::vector<std::size_t> afters = {0, m_h / 2, m_h};
    for (const double periods : {12.0, 12.5}) {
        const std::size_t partFrames = static_cast<std::size_t>(std::lround(periods * period));
        for (const std::size_t first : firsts) {
            const std::size_t end = first + partFrames;
            for (const std::size_t after : afters) {
                std::vector<float> tone(end + after);
                for (std::size_t n = 0; n < tone.size(); ++n) {
                    const double fromEnd = static_cast<double>(n) - static_cast<double>(end);
                    tone[n] = static_cast<float>(std::cos(2.0 * std::numbers::pi * fromEnd / period));
                }
                const float allowed = 1.2f * largestStep(tone);
                for (const std::size_t gap : gaps) {
                    const std::size_t every = partFrames + gap;
                    EditSession session = sessionOf(tone);
                    ASSERT_TRUE(session.apply(repeatOf(first, end, 2, every)));
                    const std::vector<float> result = readAll(session.sound());
                    float largest = 0.0f;
                    for (std::size_t n = 1; n < result.size(); ++n) {
                        // A copy of the start of the sound starts as the sound starts.
                        const bool startOfACopy = first == 0 && (n == every || n == 2 * every);
                        if (!startOfACopy) {
                            largest = std::max(largest, std::fabs(result[n] - result[n - 1]));
                        }
                    }
                    EXPECT_LE(largest, allowed)
                        << "periods " << periods << " first " << first << " after " << after << " gap " << gap;
                }
            }
        }
    }
}

TEST_P(RepeatLayerTest, TheMostCopiesGiveTheExactLength) {
    EditSession session = sessionOf(noise(m_rate));
    ASSERT_TRUE(session.apply(repeatOf(100, 100 + m_min, 99, m_min + 3)));
    EXPECT_EQ(session.sound().numFrames(), m_rate + 99 * (m_min + 3));
    EXPECT_EQ(readAll(session.sound()).size(), m_rate + 99 * (m_min + 3));
}

TEST_P(RepeatLayerTest, ARefusedRepeatChangesNothing) {
    const std::vector<float> original = noise(m_rate);
    EditSession session = sessionOf(original);
    const std::size_t a = 1000;
    const std::size_t b = a + m_min;

    EXPECT_FALSE(session.apply(repeatOf(a, b - 1, 1, m_min)));                            // too short
    EXPECT_FALSE(session.apply(repeatOf(b, a, 1, m_min)));                                // backwards
    EXPECT_FALSE(session.apply(repeatOf(m_rate - 100, m_rate + m_min, 1, m_min + 100)));  // outside
    EXPECT_FALSE(session.apply(repeatOf(a, b, 0, m_min)));                                // no copy
    EXPECT_FALSE(session.apply(repeatOf(a, b, 100, m_min)));                              // too many
    EXPECT_FALSE(session.apply(repeatOf(a, b, 1, m_min - 1)));                            // the copies would overlap
    EXPECT_FALSE(session.apply(repeatOf(a, b, 2, std::numeric_limits<std::size_t>::max())));
    EXPECT_FALSE(session.apply(EditKind::Repeat, {a, b}));  // without copies

    EXPECT_EQ(session.numEdits(), 0u);
    EXPECT_EQ(readAll(session.sound()), original);
}

TEST_P(RepeatLayerTest, TheResultIsThirtyOneMinutesAtMost) {
    EXPECT_EQ(kMaxEditedSeconds, 1860.0);
    const std::size_t longest = 1860 * m_rate;
    EditSession session(std::make_unique<LongSilence>(longest - 2 * m_min), static_cast<double>(m_rate));

    EXPECT_FALSE(session.apply(repeatOf(0, m_min, 3, m_min)));
    EXPECT_FALSE(session.apply(repeatOf(0, m_min, 2, m_min + 1)));
    EXPECT_FALSE(session.apply(repeatOf(0, m_min, 1, 2 * m_min + 1)));
    ASSERT_TRUE(session.apply(repeatOf(0, m_min, 2, m_min)));

    EXPECT_EQ(session.sound().numFrames(), longest);
    EXPECT_FALSE(session.apply(repeatOf(0, m_min, 1, m_min)));
}

TEST_P(RepeatLayerTest, ASoundLongerThanTheLimitIsNotRepeated) {
    EditSession session(std::make_unique<LongSilence>(1861 * m_rate), static_cast<double>(m_rate));

    EXPECT_FALSE(session.apply(repeatOf(0, m_min, 1, m_min)));
}

TEST_P(RepeatLayerTest, LaterEditsCountTheCopiesAndUndoGivesEachStepBack) {
    const std::vector<float> original = noise(20000);
    EditSession session = sessionOf(original);
    ASSERT_TRUE(session.apply(repeatOf(5000, 9000, 2, 4000)));
    const std::vector<float> repeated = readAll(session.sound());

    ASSERT_TRUE(session.apply(EditKind::Cut, {20000, 24000}));  // inside what only the copies made this long

    EXPECT_EQ(session.sound().numFrames(), 24000u);
    ASSERT_TRUE(session.undo());
    EXPECT_EQ(readAll(session.sound()), repeated);
    ASSERT_TRUE(session.undo());
    EXPECT_EQ(readAll(session.sound()), original);
}

TEST_P(RepeatLayerTest, AnEditedSoundRepeats) {
    const std::vector<Edit> edits = {repeatOf(5000, 9000, 2, 6000), {EditKind::Cut, {10000, 13000}}};
    EditSession session = sessionOf(noise(20000));
    for (const Edit& change : edits) {
        ASSERT_TRUE(session.apply(change));
    }

    const std::unique_ptr<core::ISampleSource> sound =
        editedSound(std::make_unique<CountedSource>(noise(20000)), static_cast<double>(m_rate), edits);

    EXPECT_EQ(readAll(*sound), readAll(session.sound()));
    const std::vector<Edit> refused = {repeatOf(5000, 9000, 0, 4000)};
    EXPECT_THROW(static_cast<void>(
                     editedSound(std::make_unique<CountedSource>(noise(20000)), static_cast<double>(m_rate), refused)),
                 std::invalid_argument);
}

/// Each joint is made of two joints of the layer below: kept, 30 reads of each; read again, 2^30.
TEST_P(RepeatLayerTest, EachRepeatKeepsItsJoint) {
    const std::size_t levels = 30;
    EditSession session(std::make_unique<CountedSource>(noise(20000), 10000), static_cast<double>(m_rate));
    for (std::size_t level = 0; level < levels; ++level) {
        const std::size_t first = 5000 + level * m_min;
        ASSERT_TRUE(session.apply(repeatOf(first, first + m_min, 2, m_min)));
    }

    EXPECT_EQ(readAll(session.sound()).size(), 20000 + levels * 2 * m_min);
}

/// 60 layers, Repeat then Cut: each cut blends two readings of the joint of the cut before.
TEST_P(RepeatLayerTest, RepeatsAndCutsOnEachOthersJointsAreReadToTheEnd) {
    EditSession session(std::make_unique<CountedSource>(noise(20000), 10000), static_cast<double>(m_rate));
    const std::size_t x = 8000;
    for (std::size_t level = 0; level < 30; ++level) {
        ASSERT_TRUE(session.apply(repeatOf(x - m_min / 2, x - m_min / 2 + m_min, 1, m_min)));
        ASSERT_TRUE(session.apply(EditKind::Cut, {x, x + m_min}));
    }

    EXPECT_EQ(readAll(session.sound()).size(), 20000u);
}

TEST_P(RepeatLayerTest, AJointThatCouldNotBeReadIsReadAgain) {
    struct Case {
        Edit change;
        std::uint64_t at;  ///< Frames that only the joint gives: the layer reads nothing below before it.
    };
    const std::vector<Case> cases = {{repeatOf(5000, 9000, 2, 7000), 11980}, {{EditKind::Cut, {5000, 9000}}, 4992}};
    for (const Case& failing : cases) {
        EditSession good = sessionOf(noise(20000));
        ASSERT_TRUE(good.apply(failing.change));
        EditSession session(std::make_unique<FailingOnceSource>(noise(20000)), static_cast<double>(m_rate));
        ASSERT_TRUE(session.apply(failing.change));
        std::vector<float> joint(16);

        EXPECT_THROW(session.sound().read(failing.at, joint), std::runtime_error);

        EXPECT_EQ(readAll(session.sound()), readAll(good.sound()));
    }
}

}  // namespace
}  // namespace muffledduck::edit
