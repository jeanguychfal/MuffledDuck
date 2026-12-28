#include "muffledduck/bridge/SplicePlanner.hpp"

#include "muffledduck/bridge/MixWriter.hpp"
#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/mix/MixSource.hpp"
#include "muffledduck/tempo/TempoSource.hpp"

#include <gtest/gtest.h>

#include <cmath>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <numbers>
#include <stdexcept>
#include <string>
#include <system_error>
#include <vector>

using namespace muffledduck;
using bridge::MixWriter;
using bridge::SplicePlanner;

namespace {

constexpr std::uint32_t kRate = 8000;

void expectSamePlan(const tempo::SplicePlan& plan, const tempo::SplicePlan& wanted) {
    EXPECT_EQ(plan.until, wanted.until);
    ASSERT_EQ(plan.splices.size(), wanted.splices.size());
    for (std::size_t i = 0; i < plan.splices.size(); ++i) {
        EXPECT_EQ(plan.splices[i].at, wanted.splices[i].at) << i;
        EXPECT_EQ(plan.splices[i].shift, wanted.splices[i].shift) << i;
        EXPECT_EQ(plan.splices[i].match, wanted.splices[i].match) << i;
    }
}

/// Whether this process has `file` open. Only Linux can tell.
bool isOpen(const std::filesystem::path& file) {
#ifdef __linux__
    for (const auto& entry : std::filesystem::directory_iterator("/proc/self/fd")) {
        std::error_code error;
        if (std::filesystem::read_symlink(entry.path(), error) == file) {
            return true;
        }
    }
#else
    static_cast<void>(file);
#endif
    return false;
}

class SplicePlannerTest : public ::testing::Test {
protected:
    void SetUp() override {
        const std::string name = ::testing::UnitTest::GetInstance()->current_test_info()->name();
        m_folder = std::filesystem::temp_directory_path() / ("md_splice_planner_" + name);
        std::filesystem::remove_all(m_folder);
        std::filesystem::create_directories(m_folder);
    }
    void TearDown() override { std::filesystem::remove_all(m_folder); }

    /// `seconds` of two tones, to be heard at 90%.
    [[nodiscard]] MixWriter::Sound sound(std::uint32_t seconds) const {
        std::vector<float> samples(seconds * kRate);
        for (std::size_t i = 0; i < samples.size(); ++i) {
            const double t = 2.0 * std::numbers::pi * static_cast<double>(i) / kRate;
            samples[i] = static_cast<float>(0.2 * std::sin(220.0 * t) + 0.1 * std::sin(87.3 * t));
        }
        const std::filesystem::path path = m_folder / "a.wav";
        std::filesystem::remove(path);
        io::WavAppender out(path, kRate, io::WavAppender::Sync::OnRequest);
        out.append(samples);
        MixWriter::Sound result{path, kRate, samples.size()};
        result.edits = {{edit::EditKind::FadeIn, {0, kRate}}};
        result.tempo = 9000;
        return result;
    }

    [[nodiscard]] tempo::SplicePlan planOfTheMix(const MixWriter::Sound& only) const {
        MixWriter writer({only}, kRate, m_folder / "mix.wav", false);
        while (writer.step() == MixWriter::Step::More) {
        }
        return writer.splices(0);
    }

    std::filesystem::path m_folder;
};

TEST_F(SplicePlannerTest, GivesThePlanOfTheWriterByStepsOf5SecondsAndClosesTheFile) {
    MixWriter::Sound only = sound(12);
    only.start = 1000 * kRate;  // ignored, as the level
    only.levelDb = 100.0f;
    SplicePlanner planner(only);
    EXPECT_EQ(planner.splices().until, 0U);
    EXPECT_FALSE(isOpen(only.file));

    ASSERT_FALSE(planner.step());
#ifdef __linux__
    EXPECT_TRUE(isOpen(only.file));
#endif
    EXPECT_GT(planner.splices().until, 5U * kRate);
    EXPECT_LT(planner.splices().until, 6U * kRate);
    ASSERT_FALSE(planner.step());
    ASSERT_TRUE(planner.step());

    EXPECT_FALSE(isOpen(only.file));
    EXPECT_TRUE(planner.step());  // and nothing more
    MixWriter::Sound mixed = sound(12);
    expectSamePlan(planner.splices(), planOfTheMix(mixed));
}

TEST_F(SplicePlannerTest, PlansASoundWithNodesAsTheWriterDoes) {
    MixWriter::Sound only = sound(12);
    only.tempo = tempo::kSameTempo;
    only.nodes = {{0, 0}, {6 * kRate, 7 * kRate}, {12 * kRate, 12 * kRate}};
    SplicePlanner planner(only);

    while (!planner.step()) {
    }

    EXPECT_FALSE(planner.splices().splices.empty());
    expectSamePlan(planner.splices(), planOfTheMix(only));
}

TEST_F(SplicePlannerTest, APlanGivenUpIsTakenOver) {
    MixWriter::Sound only = sound(12);
    {
        SplicePlanner planner(only);
        ASSERT_FALSE(planner.step());
        only.splices = planner.splices();
    }
    EXPECT_FALSE(isOpen(only.file));
    SplicePlanner planner(only);
    ASSERT_FALSE(planner.step());
    EXPECT_GT(planner.splices().until, 10U * kRate);
    ASSERT_TRUE(planner.step());

    only.splices = {};
    expectSamePlan(planner.splices(), planOfTheMix(only));
}

TEST_F(SplicePlannerTest, RefusesWhatItCannotPlanWithoutTouchingAFile) {
    MixWriter::Sound missing{m_folder / "missing.wav", kRate, 100};
    missing.tempo = 9000;
    EXPECT_NO_THROW(SplicePlanner{missing});
    for (const std::uint32_t tempo : {6999U, 15001U}) {
        MixWriter::Sound bad = missing;
        bad.tempo = tempo;
        EXPECT_THROW(SplicePlanner{bad}, std::invalid_argument) << tempo;
    }
    for (const std::uint32_t rate : {7999U, 192001U}) {
        MixWriter::Sound bad = missing;
        bad.sampleRate = rate;
        EXPECT_THROW(SplicePlanner{bad}, std::invalid_argument) << rate;
    }
}

TEST_F(SplicePlannerTest, AFileThatCannotBeReadGivesTheSameFailureAgain) {
    MixWriter::Sound missing{m_folder / "missing.wav", kRate, 100};
    missing.tempo = 9000;
    SplicePlanner planner(missing);

    EXPECT_THROW(static_cast<void>(planner.step()), mix::SoundReadError);
    EXPECT_THROW(static_cast<void>(planner.step()), mix::SoundReadError);
}

TEST_F(SplicePlannerTest, AFileCutShortWhileItIsPlannedIsClosedAndKeepsWhatWasPlanned) {
    const MixWriter::Sound only = sound(30);
    SplicePlanner planner(only);
    ASSERT_FALSE(planner.step());
    const std::uint64_t planned = planner.splices().until;
    std::filesystem::resize_file(only.file, 44 + 3 * kRate);

    EXPECT_THROW(static_cast<void>(planner.step()), mix::SoundReadError);

    EXPECT_FALSE(isOpen(only.file));
    EXPECT_EQ(planner.splices().until, planned);
}

TEST_F(SplicePlannerTest, AWrongPlanIsRefusedAndNotGivenBack) {
    MixWriter::Sound only = sound(3);
    only.splices = {{{100, 5000, 1.0f}}, 200};
    SplicePlanner planner(only);

    EXPECT_THROW(static_cast<void>(planner.step()), std::invalid_argument);

    EXPECT_TRUE(planner.splices().splices.empty());
    EXPECT_EQ(planner.splices().until, 0U);
    EXPECT_FALSE(isOpen(only.file));
}

}  // namespace
