#include "muffledduck/tempo/TempoSource.hpp"

#include "support/MelodySynth.hpp"
#include "support/PitchMeter.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <limits>
#include <memory>
#include <numbers>
#include <random>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace muffledduck::tempo {
namespace {

using test::MelodyNote;
using test::MemorySound;

constexpr std::array<std::uint32_t, 6> kSixTempos{7000, 9000, 9500, 10500, 11000, 15000};

[[nodiscard]] TempoSource makeSource(const std::vector<float>& samples, std::uint32_t rate, std::uint32_t tempo,
                                     SplicePlan known = {}) {
    return TempoSource(std::make_unique<MemorySound>(samples), rate, tempo, std::move(known));
}

[[nodiscard]] std::vector<float> readAll(TempoSource& source) {
    std::vector<float> out(static_cast<std::size_t>(source.numFrames()));
    source.read(0, out);
    return out;
}

[[nodiscard]] std::vector<float> noise(std::uint32_t rate, double seconds, std::uint32_t seed = 7) {
    std::vector<float> out(static_cast<std::size_t>(seconds * rate), 0.0f);
    test::addNoise(out, 0.1, seed);
    return out;
}

/// Notes of half a second, one after the other.
[[nodiscard]] std::vector<MelodyNote> scale(double seconds) {
    const std::array<double, 6> midis{57.0, 60.0, 64.0, 62.0, 67.0, 65.0};
    std::vector<MelodyNote> notes;
    for (std::size_t i = 0; 0.5 * static_cast<double>(i) + 0.45 < seconds; ++i) {
        const double start = 0.5 * static_cast<double>(i) + 0.05;
        notes.push_back({.start = start, .end = start + 0.4, .midi = midis[i % midis.size()], .vibratoCents = 20.0});
    }
    return notes;
}

[[nodiscard]] std::vector<float> threeSines(std::uint32_t rate, double seconds) {
    std::vector<float> out(static_cast<std::size_t>(seconds * rate));
    for (std::size_t i = 0; i < out.size(); ++i) {
        const double time = static_cast<double>(i) / rate;
        double sum = 0.0;
        for (const double hz : {440.0, 554.37, 659.26}) {
            sum += std::sin(2.0 * std::numbers::pi * hz * time);
        }
        out[i] = static_cast<float>(0.2 * sum);
    }
    return out;
}

/// A burst of 1 ms every `every` seconds, from `every` on.
[[nodiscard]] std::vector<float> clicks(std::uint32_t rate, double seconds, double every) {
    std::vector<float> out(static_cast<std::size_t>(seconds * rate), 0.0f);
    const std::size_t step = static_cast<std::size_t>(every * rate);
    for (std::size_t at = step; at + rate / 1000 < out.size(); at += step) {
        for (std::size_t i = 0; i < rate / 1000; ++i) {
            out[at + i] = i % 2 == 0 ? 0.8f : -0.8f;
        }
    }
    return out;
}

/// The first frame of each burst: above 0.2 after 2 ms of less. A splice that doubles a click repeats it a few ms
/// later, up to about 25.
[[nodiscard]] std::vector<std::size_t> clickStarts(const std::vector<float>& samples, std::uint32_t rate) {
    std::vector<std::size_t> starts;
    std::size_t quietFrom = 0;
    for (std::size_t i = 0; i < samples.size(); ++i) {
        if (std::fabs(samples[i]) > 0.2f) {
            if (starts.empty() || i >= quietFrom) {
                starts.push_back(i);
            }
            quietFrom = i + rate / 500;
        }
    }
    return starts;
}

[[nodiscard]] double rms(const std::vector<float>& samples, std::size_t first, std::size_t count) {
    double sum = 0.0;
    for (std::size_t i = first; i < first + count; ++i) {
        sum += static_cast<double>(samples[i]) * samples[i];
    }
    return std::sqrt(sum / static_cast<double>(count));
}

[[nodiscard]] float largestStep(const std::vector<float>& samples) {
    float largest = 0.0f;
    for (std::size_t i = 1; i < samples.size(); ++i) {
        largest = std::max(largest, std::fabs(samples[i] - samples[i - 1]));
    }
    return largest;
}

void expectSamePlan(const SplicePlan& plan, const SplicePlan& expected) {
    EXPECT_EQ(plan.until, expected.until);
    ASSERT_EQ(plan.splices.size(), expected.splices.size());
    for (std::size_t i = 0; i < plan.splices.size(); ++i) {
        EXPECT_EQ(plan.splices[i].at, expected.splices[i].at) << i;
        EXPECT_EQ(plan.splices[i].shift, expected.splices[i].shift) << i;
        EXPECT_EQ(plan.splices[i].match, expected.splices[i].match) << i;
    }
}

TEST(TempoSource, LengthIsTheSoundsAtTheTempo) {
    for (const std::uint32_t rate : {8000u, 11025u, 22050u, 44100u, 48000u, 96000u, 192000u}) {
        const std::vector<float> sound = noise(rate, 0.3);
        for (const std::uint32_t tempo : {7000u, 7001u, 9700u, 9999u, 10000u, 10001u, 10300u, 14999u, 15000u}) {
            TempoSource source = makeSource(sound, rate, tempo);
            const std::uint64_t expected = static_cast<std::uint64_t>(
                std::llround(static_cast<double>(sound.size()) * 10000.0 / static_cast<double>(tempo)));
            EXPECT_EQ(source.numFrames(), expected) << rate << " " << tempo;
            EXPECT_EQ(readAll(source).size(), expected);
        }
    }
}

TEST(TempoSource, SteadyNoteKeepsItsPitch) {
    constexpr std::uint32_t kRate = 48000;
    constexpr double kSeconds = 3.0;
    for (const double midi : {33.0, 45.0, 57.0, 69.0, 81.0, 89.0}) {  // 55 to 1397 Hz
        const std::vector<MelodyNote> notes{{.start = 0.0, .end = kSeconds, .midi = midi}};
        const std::vector<float> sound = test::synthSax(notes, kRate, kSeconds);
        for (const std::uint32_t tempo : kSixTempos) {
            TempoSource source = makeSource(sound, kRate, tempo);
            const std::vector<float> out = readAll(source);
            const double seconds = static_cast<double>(out.size()) / kRate;
            EXPECT_NEAR(test::meanCentsOff(out, kRate, midi, 0.3, seconds - 0.3), 0.0, 3.0) << midi << " " << tempo;
        }
    }
}

TEST(TempoSource, AtTheSameTempoNothingChanges) {
    const std::vector<float> sound = noise(48000, 1.0);
    TempoSource source = makeSource(sound, 48000, kSameTempo);
    EXPECT_EQ(readAll(source), sound);
    EXPECT_TRUE(source.splices().splices.empty());
}

TEST(TempoSource, ADoubledClickIsCountedTwice) {
    constexpr std::uint32_t kRate = 8000;
    for (const std::size_t later : {std::size_t{4}, std::size_t{12}, std::size_t{25}}) {  // ms
        std::vector<float> sound = clicks(kRate, 0.9, 0.5);
        const std::size_t first = kRate / 2;
        std::copy_n(sound.begin() + static_cast<std::ptrdiff_t>(first), kRate / 1000,
                    sound.begin() + static_cast<std::ptrdiff_t>(first + later * kRate / 1000));
        EXPECT_EQ(clickStarts(sound, kRate).size(), 2u) << later;
    }
}

TEST(TempoSource, ClicksStayInTheirPlaceAndNoneIsLostOrDoubled) {
    constexpr std::uint32_t kRate = 8000;
    const std::vector<float> sound = clicks(kRate, 120.5, 0.5);
    const std::vector<std::size_t> original = clickStarts(sound, kRate);
    ASSERT_EQ(original.size(), 240u);
    for (const std::uint32_t tempo : {7000u, 9700u, 10300u, 15000u}) {
        TempoSource source = makeSource(sound, kRate, tempo);
        const std::vector<std::size_t> found = clickStarts(readAll(source), kRate);
        ASSERT_EQ(found.size(), original.size()) << tempo;
        double worst = 0.0;
        for (std::size_t i = 0; i < found.size(); ++i) {
            const double expected = static_cast<double>(original[i]) * 10000.0 / tempo;
            worst = std::max(worst, std::fabs(static_cast<double>(found[i]) - expected) / kRate);
        }
        EXPECT_LE(worst, 0.005) << tempo;
    }
}

TEST(TempoSource, NoFrameIsFarFromItsIdealPlace) {
    constexpr double kSeconds = 4.0;
    for (const std::uint32_t rate : {8000u, 44100u, 48000u}) {
        const std::vector<std::vector<float>> sounds{
            noise(rate, kSeconds), threeSines(rate, kSeconds), clicks(rate, kSeconds, 0.13),
            test::synthSax(scale(kSeconds), rate, kSeconds), test::synthGuitar(scale(kSeconds), rate, kSeconds)};
        for (std::size_t s = 0; s < sounds.size(); ++s) {
            for (const std::uint32_t tempo : {7000u, 7700u, 8500u, 9000u, 9500u, 9700u, 9900u, 9999u, 10001u, 10100u,
                                              10300u, 10500u, 11000u, 12000u, 13000u, 14000u, 15000u}) {
                if (rate != 48000 && tempo % 500 != 0) {
                    continue;
                }
                TempoSource source = makeSource(sounds[s], rate, tempo);
                while (!source.plan(source.numFrames())) {
                }
                const SplicePlan& plan = source.splices();
                EXPECT_EQ(plan.until, source.numFrames());
                const double ratio = tempo / 10000.0;
                std::size_t k = 0;
                std::int64_t shift = 0;
                double worst = 0.0;
                for (std::uint64_t n = 0; n < source.numFrames(); ++n) {
                    while (k < plan.splices.size() && plan.splices[k].at <= n) {
                        shift = plan.splices[k].shift;
                        ++k;
                    }
                    const double frame = static_cast<double>(n);
                    worst = std::max(worst, std::fabs(frame + static_cast<double>(shift) - ratio * frame));
                }
                EXPECT_LE(worst / rate, 0.013) << rate << " sound " << s << " tempo " << tempo;
                for (const Splice& splice : plan.splices) {
                    EXPECT_GE(splice.match, 0.0f);
                    EXPECT_LE(splice.match, 1.0f);
                }
            }
        }
    }
}

TEST(TempoSource, HeldSoundsKeepTheirLevel) {
    constexpr std::uint32_t kRate = 48000;
    constexpr std::size_t kWindow = kRate / 50;  // 20 ms
    const std::vector<float> sound = threeSines(kRate, 5.0);
    const double level = rms(sound, 0, sound.size());
    for (const std::uint32_t tempo : {9500u, 10500u}) {
        TempoSource source = makeSource(sound, kRate, tempo);
        const std::vector<float> out = readAll(source);
        double lowest = level;
        for (std::size_t first = 0; first + kWindow + kRate / 200 < out.size(); first += kRate / 200) {
            lowest = std::min(lowest, rms(out, first, kWindow));
        }
        EXPECT_GE(20.0 * std::log10(lowest / level), -1.5) << tempo;
    }
}

// Noise has no good place to jump: its two sides are little alike, and a plain crossfade would dip by 2 dB.
TEST(TempoSource, ASpliceOfUnlikeSidesKeepsTheLevel) {
    constexpr std::uint32_t kRate = 48000;
    constexpr std::size_t kWindow = kRate / 200;  // 5 ms
    const std::vector<float> sound = noise(kRate, 5.0);
    const double level = rms(sound, 0, sound.size());
    for (const std::uint32_t tempo : {7000u, 15000u}) {
        TempoSource source = makeSource(sound, kRate, tempo);
        const std::vector<float> out = readAll(source);
        double sum = 0.0;
        std::size_t count = 0;
        for (const Splice& splice : source.splices().splices) {
            if (splice.at + kWindow < out.size()) {
                sum += std::pow(rms(out, static_cast<std::size_t>(splice.at) - kWindow / 2, kWindow) / level, 2.0);
                ++count;
            }
        }
        ASSERT_GT(count, 20u) << tempo;
        EXPECT_NEAR(10.0 * std::log10(sum / static_cast<double>(count)), 0.0, 0.8) << tempo;
    }
}

TEST(TempoSource, SplicesMakeNoJump) {
    constexpr std::uint32_t kRate = 48000;
    const std::vector<float> sound = test::synthSax(scale(5.0), kRate, 5.0);
    for (const std::uint32_t tempo : kSixTempos) {
        TempoSource source = makeSource(sound, kRate, tempo);
        const std::vector<float> out = readAll(source);
        EXPECT_FALSE(source.splices().splices.empty());
        EXPECT_LE(largestStep(out), 1.3f * largestStep(sound)) << tempo;
    }
}

TEST(TempoSource, AnyOrderOfReadingGivesTheSameSamples) {
    constexpr std::uint32_t kRate = 48000;
    const std::vector<float> sound = test::synthGuitar(scale(3.0), kRate, 3.0);
    for (const std::uint32_t tempo : {7000u, 10300u}) {
        TempoSource whole = makeSource(sound, kRate, tempo);
        const std::vector<float> expected = readAll(whole);

        for (const std::size_t block : {std::size_t{1}, std::size_t{77}, std::size_t{1000}}) {
            TempoSource source = makeSource(sound, kRate, tempo);
            const std::size_t size = block == 1 ? kRate / 2 : expected.size();
            std::vector<float> out(size);
            for (std::size_t first = 0; first < size; first += block) {
                source.read(first, std::span<float>(out).subspan(first, std::min(block, size - first)));
            }
            EXPECT_TRUE(std::equal(out.begin(), out.end(), expected.begin())) << tempo << " " << block;
        }

        TempoSource backwards = makeSource(sound, kRate, tempo);
        std::vector<float> out(expected.size());
        std::size_t end = out.size();
        while (end > 0) {
            const std::size_t first = end > 1000 ? end - 1000 : 0;
            backwards.read(first, std::span<float>(out).subspan(first, end - first));
            end = first;
        }
        EXPECT_EQ(out, expected) << tempo;
        expectSamePlan(backwards.splices(), whole.splices());
    }
}

TEST(TempoSource, PlanCanBeCutAndGivenBack) {
    constexpr std::uint32_t kRate = 48000;
    // The clicks: a resumed plan must find the same attacks, though it looks for them from the middle of the sound.
    const std::vector<std::vector<float>> sounds{test::synthSax(scale(5.0), kRate, 5.0), clicks(kRate, 6.0, 0.13)};
    const std::vector<std::pair<std::size_t, std::uint32_t>> cases{
        {0, 7000}, {0, 9700}, {0, 15000}, {1, 7000}, {1, 11000}};
    for (const auto& [which, tempo] : cases) {
        const std::vector<float>& sound = sounds[which];
        TempoSource whole = makeSource(sound, kRate, tempo);
        const std::vector<float> expected = readAll(whole);

        TempoSource first = makeSource(sound, kRate, tempo);
        ASSERT_TRUE(first.plan(first.numFrames() / 2));
        const SplicePlan half = first.splices();
        ASSERT_LT(half.until, first.numFrames());

        TempoSource resumed = makeSource(sound, kRate, tempo, half);
        EXPECT_EQ(readAll(resumed), expected) << tempo;
        expectSamePlan(resumed.splices(), whole.splices());

        TempoSource given = makeSource(sound, kRate, tempo, whole.splices());
        EXPECT_EQ(readAll(given), expected) << tempo;
        expectSamePlan(given.splices(), whole.splices());

        // The end of the result, read first: what is missing of the plan is made then.
        TempoSource end = makeSource(sound, kRate, tempo, half);
        std::vector<float> last(1000);
        end.read(end.numFrames() - last.size(), last);
        EXPECT_TRUE(std::equal(last.begin(), last.end(), expected.end() - 1000)) << tempo;
    }
}

TEST(TempoSource, PlansByPiecesOfFiveSeconds) {
    constexpr std::uint32_t kRate = 8000;
    TempoSource source = makeSource(noise(kRate, 12.0), kRate, 9700);
    EXPECT_TRUE(source.plan(0));
    EXPECT_TRUE(source.splices().splices.empty());
    EXPECT_FALSE(source.plan(source.numFrames()));
    EXPECT_GT(source.splices().until, 4u * kRate);
    EXPECT_LT(source.splices().until, 7u * kRate);
    EXPECT_FALSE(source.plan(source.numFrames()));
    EXPECT_TRUE(source.plan(source.numFrames()));
    EXPECT_EQ(source.splices().until, source.numFrames());
}

/// Fails once, at the given read.
class FailingSound final : public core::ISampleSource {
public:
    FailingSound(std::vector<float> samples, int failAt) : m_sound(std::move(samples)), m_left(failAt) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_sound.numFrames(); }

    void read(std::uint64_t first, std::span<float> out) override {
        if (m_left-- == 0) {
            throw std::runtime_error("gone");
        }
        m_sound.read(first, out);
    }

private:
    MemorySound m_sound;
    int m_left = 0;
};

TEST(TempoSource, AFailedReadOfTheSoundCanBeTriedAgain) {
    constexpr std::uint32_t kRate = 8000;
    const std::vector<float> sound = test::synthGuitar(scale(3.0), kRate, 3.0);
    TempoSource clean = makeSource(sound, kRate, 8000);
    const std::vector<float> expected = readAll(clean);
    for (int failAt = 0; failAt < 40; ++failAt) {
        TempoSource source(std::make_unique<FailingSound>(sound, failAt), kRate, 8000);
        std::vector<float> out(expected.size());
        try {
            source.read(0, out);
        } catch (const std::runtime_error&) {
            source.read(0, out);
        }
        EXPECT_EQ(out, expected) << failAt;
    }
}

TEST(TempoSource, AHairFromTheSameTempoNeedsNoSplice) {
    constexpr std::uint32_t kRate = 48000;
    const std::vector<float> sound = noise(kRate, 10.0);
    TempoSource source = makeSource(sound, kRate, 10001);
    const std::vector<float> out = readAll(source);
    EXPECT_TRUE(source.splices().splices.empty());
    EXPECT_TRUE(std::equal(out.begin(), out.end() - kRate / 200, sound.begin()));
    EXPECT_EQ(out.back(), 0.0f);  // the last 5 ms fade out
}

TEST(TempoSource, SilenceStaysSilent) {
    const std::vector<float> sound(48000, 0.0f);
    for (const std::uint32_t tempo : {7000u, 15000u}) {
        TempoSource source = makeSource(sound, 48000, tempo);
        for (const float sample : readAll(source)) {
            ASSERT_EQ(sample, 0.0f);
        }
    }
}

TEST(TempoSource, AVeryShortSoundHasItsLength) {
    for (const std::size_t frames : {std::size_t{0}, std::size_t{1}, std::size_t{100}, std::size_t{2000}}) {
        const std::vector<float> sound(frames, 0.25f);
        for (const std::uint32_t tempo : {7000u, 15000u}) {
            TempoSource source = makeSource(sound, 48000, tempo);
            EXPECT_EQ(source.numFrames(), (frames * 10000 + tempo / 2) / tempo);
            EXPECT_EQ(readAll(source).size(), source.numFrames());
        }
    }
}

TEST(TempoSource, RefusesWhatItCannotDo) {
    const std::vector<float> sound(48000, 0.0f);
    EXPECT_THROW(TempoSource(nullptr, 48000, 10000), std::invalid_argument);
    EXPECT_THROW((void)makeSource(sound, 7999, 10000), std::invalid_argument);
    EXPECT_THROW((void)makeSource(sound, 192001, 10000), std::invalid_argument);
    EXPECT_THROW((void)makeSource(sound, 48000, 6999), std::invalid_argument);
    EXPECT_THROW((void)makeSource(sound, 48000, 15001), std::invalid_argument);
    EXPECT_NO_THROW((void)makeSource(sound, 8000, 7000));
    EXPECT_NO_THROW((void)makeSource(sound, 192000, 15000));
}

TEST(TempoSource, RefusesAPlanThatIsNotOfThisSoundAndTempo) {
    const std::vector<float> sound(48000, 0.0f);
    const auto refused = [&sound](std::uint32_t tempo, const SplicePlan& plan) {
        EXPECT_THROW((void)makeSource(sound, 48000, tempo, plan), std::invalid_argument);
    };
    // 14 ms are 672 frames.
    EXPECT_NO_THROW((void)makeSource(sound, 48000, 10000, {{{100, 672, 1.0f}}, 200}));
    refused(10000, {{{100, 673, 1.0f}}, 200});
    refused(10000, {{{100, -673, 1.0f}}, 200});
    refused(10000, {{{100, 0, 1.0f}, {100, 0, 1.0f}}, 200});  // not increasing
    refused(10000, {{{100, 0, 1.0f}, {50, 0, 1.0f}}, 200});
    refused(10000, {{{48000, 0, 1.0f}}, 48000});  // beyond the result
    refused(10000, {{}, 48001});
    refused(15000, {{}, 32000});                      // without splices, far from the ideal place
    refused(15000, {{{30000, 15000, 1.0f}}, 30100});  // too late
    for (const float match :
         {-1.0f, -0.01f, 1.01f, std::numeric_limits<float>::quiet_NaN(), std::numeric_limits<float>::infinity()}) {
        refused(10000, {{{100, 0, match}}, 200});
    }
    EXPECT_NO_THROW((void)makeSource(sound, 48000, 10000, {{{100, 0, 0.0f}}, 200}));
}

TEST(TempoSource, SaysWhyItRefusesAPlan) {
    const std::vector<float> sound(48000, 0.0f);
    const auto reason = [&sound](const SplicePlan& plan) {
        try {
            (void)makeSource(sound, 48000, 10000, plan);
        } catch (const std::invalid_argument& refusal) {
            return std::string(refusal.what());
        }
        return std::string();
    };
    EXPECT_EQ(reason({{{48000, 0, 1.0f}}, 48000}), "the plan goes beyond the result");
    EXPECT_EQ(reason({{}, 48001}), "the plan goes beyond the result");
    EXPECT_EQ(reason({{{100, 673, 1.0f}}, 200}), "the plan leads too far from the ideal place");
    EXPECT_EQ(reason({{{100, 0, 2.0f}}, 200}), "the match of a splice is not 0 to 1");
}

// ---- A tempo that varies (ADR 0022) ----

/// Nodes every 0.3 to 0.8 s of the result, at speeds up to `off` from 100%, within the limits.
[[nodiscard]] std::vector<Node> wavering(std::uint64_t frames, std::uint32_t rate, double off, std::uint32_t seed) {
    std::mt19937 random(seed);
    std::vector<Node> nodes{{0, 0}};
    while (nodes.back().sound < frames) {
        const double seconds = 0.3 + 0.5 * static_cast<double>(random() % 1001) / 1000.0;
        const double speed = std::clamp(1.0 + off * (static_cast<double>(random() % 2001) / 1000.0 - 1.0), 0.7, 1.5);
        std::uint64_t heard = static_cast<std::uint64_t>(seconds * rate);
        std::uint64_t sound = static_cast<std::uint64_t>(std::llround(static_cast<double>(heard) * speed));
        if (nodes.back().sound + sound > frames) {
            sound = frames - nodes.back().sound;
            heard = static_cast<std::uint64_t>(std::llround(static_cast<double>(sound) / speed));
        }
        nodes.push_back({nodes.back().sound + sound, nodes.back().heard + std::max<std::uint64_t>(1, heard)});
    }
    return nodes;
}

[[nodiscard]] TempoSource makeVarying(const std::vector<float>& samples, std::uint32_t rate,
                                      const std::vector<Node>& nodes, SplicePlan known = {}) {
    return TempoSource(std::make_unique<MemorySound>(samples), rate, nodes, std::move(known));
}

/// The frame of the result where the frame `sound` of the sound should be heard.
[[nodiscard]] double heardAt(const std::vector<Node>& nodes, double sound) {
    std::size_t i = 1;
    while (i + 1 < nodes.size() && static_cast<double>(nodes[i].sound) < sound) {
        ++i;
    }
    const Node& from = nodes[i - 1];
    return static_cast<double>(from.heard) + (sound - static_cast<double>(from.sound)) *
                                                 static_cast<double>(nodes[i].heard - from.heard) /
                                                 static_cast<double>(nodes[i].sound - from.sound);
}

/// The largest distance, in frames of the sound, from the ideal place: at both sides of every splice, at every node
/// and at the end. Between those it changes evenly.
[[nodiscard]] double worstError(const SplicePlan& plan, const std::vector<Node>& nodes) {
    double worst = 0.0;
    std::size_t node = 1;
    std::int64_t shift = 0;
    const auto at = [&](std::uint64_t frame) {
        std::size_t i = 1;
        while (i + 1 < nodes.size() && nodes[i].heard < frame) {
            ++i;
        }
        const Node& from = nodes[i - 1];
        const double ideal = static_cast<double>(from.sound) + static_cast<double>(frame - from.heard) *
                                                                   static_cast<double>(nodes[i].sound - from.sound) /
                                                                   static_cast<double>(nodes[i].heard - from.heard);
        worst = std::max(worst, std::fabs(static_cast<double>(frame) + static_cast<double>(shift) - ideal));
    };
    for (const Splice& splice : plan.splices) {
        for (; node < nodes.size() && nodes[node].heard <= splice.at; ++node) {
            at(nodes[node].heard);
        }
        at(splice.at);
        shift = splice.shift;
        at(splice.at);
    }
    for (; node < nodes.size(); ++node) {
        at(nodes[node].heard);
    }
    return worst;
}

[[nodiscard]] SplicePlan wholePlan(TempoSource& source) {
    while (!source.plan(source.numFrames())) {
    }
    return source.splices();
}

TEST(TempoSourceVarying, NoSpliceOrNodeIsFarFromItsIdealPlace) {
    constexpr std::uint32_t kRate = 8000;
    constexpr double kSeconds = 6.0;
    const std::vector<std::vector<float>> sounds{
        noise(kRate, kSeconds), threeSines(kRate, kSeconds), clicks(kRate, kSeconds, 0.13),
        test::synthSax(scale(kSeconds), kRate, kSeconds), test::synthGuitar(scale(kSeconds), kRate, kSeconds)};
    for (std::uint32_t seed = 0; seed < sounds.size(); ++seed) {
        for (const double off : {0.03, 0.10, 0.40}) {
            const std::vector<Node> nodes = wavering(sounds[seed].size(), kRate, off, seed);
            TempoSource source = makeVarying(sounds[seed], kRate, nodes);
            EXPECT_EQ(source.numFrames(), nodes.back().heard);
            const SplicePlan plan = wholePlan(source);
            EXPECT_LE(worstError(plan, nodes) / kRate, 0.013) << seed << " " << off;
            // What it plans is what it takes back.
            EXPECT_NO_THROW((void)makeVarying(sounds[seed], kRate, nodes, plan)) << seed << " " << off;
        }
    }
}

TEST(TempoSourceVarying, PiecesShorterThanTheGapBetweenSplicesKeepTheErrorBound) {
    constexpr std::uint32_t kRate = 16000;
    const std::vector<float> sound = noise(kRate, 6.0);
    for (const std::uint32_t seed : {0u, 6u}) {
        std::mt19937 random(seed);
        std::vector<Node> nodes{{0, 0}, {kRate, kRate}};  // as recorded first: the fade is not that of the first piece
        while (nodes.back().sound < sound.size()) {
            const std::uint64_t part =
                std::min<std::uint64_t>(kRate * (20 + random() % 101) / 1000, sound.size() - nodes.back().sound);
            const double speed = random() % 2 != 0 ? 1.5 : 0.7;
            const std::uint64_t heard =
                std::max<std::uint64_t>(1, static_cast<std::uint64_t>(std::llround(static_cast<double>(part) / speed)));
            nodes.push_back({nodes.back().sound + part, nodes.back().heard + heard});
        }
        TempoSource source = makeVarying(sound, kRate, nodes);
        EXPECT_LE(worstError(wholePlan(source), nodes) / kRate, 0.013) << seed;
    }
}

TEST(TempoSourceVarying, TwoNodesGiveTheSamplesOfOneTempo) {
    constexpr std::uint32_t kRate = 16000;
    const std::vector<float> sound = test::synthSax(scale(1.0), kRate, 1.0);
    for (const std::uint32_t tempo : {7000u, 9999u, 10000u, 10300u, 15000u}) {
        TempoSource one = makeSource(sound, kRate, tempo);
        TempoSource two = makeVarying(sound, kRate, {{0, 0}, {sound.size(), one.numFrames()}});
        EXPECT_EQ(readAll(two), readAll(one)) << tempo;
        expectSamePlan(two.splices(), one.splices());
    }
}

TEST(TempoSourceVarying, ALengthOneFrameOffThatOfATempoKeepsTheErrorBound) {
    constexpr std::uint32_t kRate = 8000;
    const std::vector<float> sound = noise(kRate, 2.0);
    // Not the limits themselves: a frame further than them is refused.
    for (const std::uint32_t tempo : {7001u, 9700u, 10000u, 14999u}) {
        const std::uint64_t length = makeSource(sound, kRate, tempo).numFrames();
        for (const std::uint64_t other : {length - 1, length + 1}) {
            const std::vector<Node> nodes{{0, 0}, {sound.size(), other}};
            TempoSource source = makeVarying(sound, kRate, nodes);
            EXPECT_EQ(source.numFrames(), other);
            EXPECT_LE(worstError(wholePlan(source), nodes) / kRate, 0.013) << tempo << " " << other;
        }
    }
}

TEST(TempoSourceVarying, AnyOrderOfReadingAndACutPlanGiveTheSameSamples) {
    constexpr std::uint32_t kRate = 8000;
    const std::vector<float> sound = test::synthGuitar(scale(6.0), kRate, 6.0);
    const std::vector<Node> nodes = wavering(sound.size(), kRate, 0.2, 11);
    TempoSource whole = makeVarying(sound, kRate, nodes);
    const std::vector<float> expected = readAll(whole);

    TempoSource backwards = makeVarying(sound, kRate, nodes);
    std::vector<float> out(expected.size());
    for (std::size_t end = out.size(); end > 0;) {
        const std::size_t first = end > 777 ? end - 777 : 0;
        backwards.read(first, std::span<float>(out).subspan(first, end - first));
        end = first;
    }
    EXPECT_EQ(out, expected);
    expectSamePlan(backwards.splices(), whole.splices());

    TempoSource first = makeVarying(sound, kRate, nodes);
    ASSERT_FALSE(first.plan(first.numFrames()));
    TempoSource resumed = makeVarying(sound, kRate, nodes, first.splices());
    EXPECT_EQ(readAll(resumed), expected);
    expectSamePlan(resumed.splices(), whole.splices());
}

TEST(TempoSourceVarying, ClicksAtTheNodesStayInTheirPlaceAndNoneIsLostOrDoubled) {
    constexpr std::uint32_t kRate = 8000;
    const std::vector<float> sound = clicks(kRate, 10.5, 0.5);
    const std::vector<std::size_t> original = clickStarts(sound, kRate);
    for (const double off : {0.1, 0.4}) {
        // A node on every click, where the speed changes.
        std::mt19937 random(5);
        std::vector<Node> nodes{{0, 0}};
        for (const std::size_t click : original) {
            const double speed =
                std::clamp(1.0 + off * (static_cast<double>(random() % 2001) / 1000.0 - 1.0), 0.7, 1.5);
            const double length = static_cast<double>(click - nodes.back().sound) / speed;
            nodes.push_back({click, nodes.back().heard + static_cast<std::uint64_t>(std::llround(length))});
        }
        nodes.push_back({sound.size(), nodes.back().heard + sound.size() - nodes.back().sound});
        TempoSource source = makeVarying(sound, kRate, nodes);
        const std::vector<std::size_t> found = clickStarts(readAll(source), kRate);
        ASSERT_EQ(found.size(), original.size()) << off;
        for (std::size_t i = 0; i < found.size(); ++i) {
            // 13 ms of the recording: longer as heard where it is slower.
            const double allowed = 0.013 / std::max(0.7, 1.0 - off) * kRate;
            EXPECT_NEAR(static_cast<double>(found[i]), heardAt(nodes, static_cast<double>(original[i])), allowed)
                << off << " " << i;
        }
    }
}

TEST(TempoSourceVarying, ASteadyNoteKeepsItsPitch) {
    constexpr std::uint32_t kRate = 48000;
    constexpr double kSeconds = 2.0;
    const std::vector<MelodyNote> notes{{.start = 0.0, .end = kSeconds, .midi = 57.0}};
    const std::vector<float> sound = test::synthSax(notes, kRate, kSeconds);
    TempoSource source = makeVarying(sound, kRate, wavering(sound.size(), kRate, 0.13, 3));
    const std::vector<float> out = readAll(source);
    const double seconds = static_cast<double>(out.size()) / kRate;
    EXPECT_NEAR(test::meanCentsOff(out, kRate, 57.0, 0.3, seconds - 0.3), 0.0, 3.0);
    EXPECT_LE(largestStep(out), 1.3f * largestStep(sound));
}

TEST(TempoSourceVarying, NodesAlongTheDiagonalGiveTheSoundItself) {
    const std::vector<float> sound = noise(8000, 1.0);
    TempoSource source = makeVarying(sound, 8000, {{0, 0}, {3000, 3000}, {8000, 8000}});
    EXPECT_EQ(readAll(source), sound);
    EXPECT_TRUE(source.splices().splices.empty());
}

TEST(TempoSourceVarying, RefusesNodesThatDoNotFitTheSound) {
    const std::vector<float> sound(48000, 0.0f);
    const auto refused = [&sound](const std::vector<Node>& nodes) {
        EXPECT_THROW((void)makeVarying(sound, 48000, nodes), std::invalid_argument) << nodes.size();
    };
    refused({});
    refused({{0, 0}});
    refused({{1, 0}, {48000, 48000}});
    refused({{0, 1}, {48000, 48000}});
    refused({{0, 0}, {47999, 48000}});
    refused({{0, 0}, {48001, 48000}});
    refused({{0, 0}, {24000, 24000}, {24000, 24001}, {48000, 48000}});  // not increasing
    refused({{0, 0}, {24000, 24000}, {24001, 24000}, {48000, 48000}});
    refused({{0, 0}, {50000, 50000}, {48000, 48000}});
    refused({{0, 0}, {48000, std::numeric_limits<std::uint64_t>::max()}});
    EXPECT_THROW(TempoSource(nullptr, 48000, std::vector<Node>{{0, 0}, {1, 1}}), std::invalid_argument);
    EXPECT_THROW((void)makeVarying(sound, 7999, {{0, 0}, {48000, 48000}}), std::invalid_argument);
}

TEST(TempoSourceVarying, ASpeedIsAllowedOneFrameOfRoundingPastTheLimits) {
    const std::vector<float> sound(48000, 0.0f);
    // The first pair lasts `heard` frames for 21000 of the sound: 30000 at 70%, 14000 at 150%.
    const auto make = [&sound](std::uint64_t heard) {
        (void)makeVarying(sound, 48000, {{0, 0}, {21000, heard}, {48000, heard + 27000}});
    };
    for (const std::uint64_t heard : {30000u, 30001u, 29999u, 14000u, 13999u, 14001u}) {
        EXPECT_NO_THROW(make(heard)) << heard;
    }
    EXPECT_THROW(make(30435), std::invalid_argument);  // 69%
    EXPECT_THROW(make(30002), std::invalid_argument);
    EXPECT_THROW(make(13907), std::invalid_argument);  // 151%
    EXPECT_THROW(make(13998), std::invalid_argument);
    // A pair whose length at 70% or 150% is no whole number: rounded either way.
    const auto odd = [&sound](std::uint64_t heard) {
        (void)makeVarying(sound, 48000, {{0, 0}, {10000, heard}, {48000, heard + 38000}});
    };
    for (const std::uint64_t heard : {14285u, 14286u, 6666u, 6667u}) {
        EXPECT_NO_THROW(odd(heard)) << heard;
    }
}

TEST(TempoSourceVarying, RefusesAPlanThatIsFarFromItsNodes) {
    const std::vector<float> sound(48000, 0.0f);
    // Half as fast again, then slower: with no splice, only the node in the middle is far from the diagonal.
    const std::vector<Node> nodes{{0, 0}, {24000, 20000}, {48000, 48000}};
    EXPECT_THROW((void)makeVarying(sound, 48000, nodes, {{}, 48000}), std::invalid_argument);
    EXPECT_THROW((void)makeVarying(sound, 48000, nodes, {{{30000, 0, 1.0f}}, 30100}), std::invalid_argument);
    EXPECT_NO_THROW((void)makeVarying(sound, 48000, nodes, {{}, 3000}));
}

}  // namespace
}  // namespace muffledduck::tempo
