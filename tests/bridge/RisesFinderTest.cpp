#include "muffledduck/bridge/RisesFinder.hpp"

#include "muffledduck/beat/Rises.hpp"
#include "muffledduck/io/WavFile.hpp"
#include "support/MelodySynth.hpp"

#include <gtest/gtest.h>

#include <array>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <limits>
#include <stdexcept>
#include <string>
#include <system_error>
#include <vector>

namespace {

namespace beat = muffledduck::beat;
namespace bridge = muffledduck::bridge;
namespace io = muffledduck::io;
using bridge::RisesFinder;
using muffledduck::test::MemorySound;

constexpr std::uint32_t kRate = 16000;

std::string littleEndian(std::uint64_t value, int numBytes) {
    std::string result;
    for (int i = 0; i < numBytes; ++i) {
        result += static_cast<char>((value >> (8U * static_cast<unsigned>(i))) & 0xFFU);
    }
    return result;
}

/// A mono 32-bit float WAV: the samples are read back exactly, the ones that are no number too.
std::string floatWav(const std::vector<float>& samples, std::uint32_t sampleRate, std::uint16_t channels = 1) {
    const std::uint64_t dataSize = samples.size() * sizeof(float);
    std::string bytes = "RIFF" + littleEndian(36U + dataSize, 4) + "WAVEfmt " + littleEndian(16, 4) +
                        littleEndian(3, 2) + littleEndian(channels, 2) + littleEndian(sampleRate, 4) +
                        littleEndian(std::uint64_t{sampleRate} * sizeof(float) * channels, 4) +
                        littleEndian(sizeof(float) * channels, 2) + littleEndian(32, 2) + "data" +
                        littleEndian(dataSize, 4);
    for (const float sample : samples) {
        std::uint32_t bits = 0;
        std::memcpy(&bits, &sample, sizeof(bits));
        bytes += littleEndian(bits, 4);
    }
    return bytes;
}

/// A decaying click every half second: 16 s, so that the sound takes four steps of 5 s.
std::vector<float> clicks() {
    std::vector<float> samples(16 * kRate, 0.0f);
    for (std::size_t at = kRate / 4; at + 400 < samples.size(); at += kRate / 2) {
        for (std::size_t i = 0; i < 400; ++i) {
            samples[at + i] = (i % 16 < 8 ? 0.5f : -0.5f) * (1.0f - static_cast<float>(i) / 400.0f);
        }
    }
    return samples;
}

std::vector<float> risesOf(const std::vector<float>& samples, std::uint32_t sampleRate) {
    MemorySound sound(samples);
    beat::Rises rises(sound, sampleRate);
    while (!rises.step()) {
    }
    return rises.values();
}

/// Steps to the end. Returns the number of steps.
int run(RisesFinder& finder) {
    int steps = 1;
    while (!finder.step() && steps < 100) {
        ++steps;
    }
    return steps;
}

std::string bytesOf(const std::filesystem::path& file) {
    std::ifstream in(file, std::ios::binary);
    return {std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>()};
}

/// Whether this process holds the file open. Only Linux can tell; Windows refuses to delete an open file instead.
bool isOpen(const std::filesystem::path& file) {
    std::error_code error;
    for (const auto& entry : std::filesystem::directory_iterator("/proc/self/fd", error)) {
        if (std::filesystem::read_symlink(entry.path(), error) == std::filesystem::weakly_canonical(file, error)) {
            return true;
        }
    }
    return false;
}

/// A folder of its own for each test, removed afterwards.
class RisesFinderTest : public ::testing::Test {
protected:
    void SetUp() override {
        const std::string name = ::testing::UnitTest::GetInstance()->current_test_info()->name();
        m_folder = std::filesystem::temp_directory_path() / ("md_rises_finder_" + name);
        std::filesystem::remove_all(m_folder);
        std::filesystem::create_directories(m_folder);
    }
    void TearDown() override { std::filesystem::remove_all(m_folder); }

    [[nodiscard]] std::filesystem::path file(const std::string& name) const { return m_folder / name; }

    [[nodiscard]] std::filesystem::path write(const std::string& name, const std::string& bytes) const {
        std::ofstream(file(name), std::ios::binary).write(bytes.data(), static_cast<std::streamsize>(bytes.size()));
        return file(name);
    }

private:
    std::filesystem::path m_folder;
};

TEST_F(RisesFinderTest, GivesTheRisesOfTheSamplesOfTheFileAndLeavesItAsItWas) {
    const std::vector<float> samples = clicks();
    const std::string bytes = floatWav(samples, kRate);
    const std::filesystem::path path = write("a.wav", bytes);
    const std::vector<float> wanted = risesOf(samples, kRate);
    ASSERT_EQ(wanted.size(), 16U * beat::kRisesPerSecond);

    RisesFinder finder(path, kRate, samples.size());
    EXPECT_TRUE(finder.values().empty());
    run(finder);

    EXPECT_EQ(finder.values(), wanted);
    EXPECT_EQ(bytesOf(path), bytes);
}

TEST_F(RisesFinderTest, ReadsASampleThatIsNotANumberAsSilence) {
    std::vector<float> samples = clicks();
    samples[4000] = samples[4001] = std::numeric_limits<float>::quiet_NaN();
    samples[9000] = std::numeric_limits<float>::infinity();
    const std::filesystem::path path = write("a.wav", floatWav(samples, kRate));
    samples[4000] = samples[4001] = samples[9000] = 0.0f;

    RisesFinder finder(path, kRate, samples.size());
    run(finder);

    EXPECT_EQ(finder.values(), risesOf(samples, kRate));
}

TEST_F(RisesFinderTest, GoesByStepsOfFiveSecondsAndItsPermilleNeverGoesBack) {
    const std::vector<float> samples = clicks();
    RisesFinder finder(write("a.wav", floatWav(samples, kRate)), kRate, samples.size());
    EXPECT_EQ(finder.permille(), 0);

    int before = 0;
    int steps = 1;
    while (!finder.step()) {
        ++steps;
        ASSERT_LT(steps, 100);
        EXPECT_GT(finder.permille(), before);
        EXPECT_LT(finder.permille(), 1000);
        before = finder.permille();
    }

    EXPECT_EQ(steps, 4);  // 16 s
    EXPECT_EQ(finder.permille(), 1000);
    EXPECT_TRUE(finder.step());  // and nothing more
    EXPECT_EQ(finder.permille(), 1000);
}

TEST_F(RisesFinderTest, AnEmptyRecordingIsDoneAtOnceWithoutRises) {
    const std::filesystem::path path = write("a.wav", floatWav({}, kRate));
    RisesFinder finder(path, kRate, 0);

    EXPECT_TRUE(finder.step());

    EXPECT_TRUE(finder.values().empty());
    EXPECT_EQ(finder.permille(), 1000);
}

TEST_F(RisesFinderTest, TouchesNoFileBeforeTheFirstStepAndClosesItWithTheLast) {
    const std::vector<float> samples = clicks();
    RisesFinder early(file("later.wav"), kRate, samples.size());
    const std::filesystem::path path = write("later.wav", floatWav(samples, kRate));

    ASSERT_FALSE(early.step());
#ifdef __linux__
    EXPECT_TRUE(isOpen(path));
#endif
    run(early);

    EXPECT_FALSE(isOpen(path));
    EXPECT_TRUE(std::filesystem::remove(path));
    EXPECT_FALSE(early.values().empty());
}

TEST_F(RisesFinderTest, ClosesTheFileOfASearchGivenUp) {
    const std::vector<float> samples = clicks();
    const std::filesystem::path path = write("a.wav", floatWav(samples, kRate));
    {
        RisesFinder finder(path, kRate, samples.size());
        ASSERT_FALSE(finder.step());
    }
    EXPECT_FALSE(isOpen(path));
    EXPECT_TRUE(std::filesystem::remove(path));
}

TEST_F(RisesFinderTest, RefusesAFileThatIsMissingChangedOrNotASound) {
    const std::vector<float> samples(8000, 0.1f);
    const std::string good = floatWav(samples, kRate);
    struct Case {
        std::filesystem::path path;
        std::uint32_t rate;
        std::uint64_t frames;
    };
    const std::array<Case, 5> cases{{
        {file("missing.wav"), kRate, 8000},
        {write("rate.wav", good), kRate + 1, 8000},
        {write("length.wav", good), kRate, 7999},
        {write("stereo.wav", floatWav(samples, kRate, 2)), kRate, 4000},
        {write("text.wav", "not a sound"), kRate, 8000},
    }};
    for (const Case& bad : cases) {
        SCOPED_TRACE(bad.path.filename().string());
        RisesFinder finder(bad.path, bad.rate, bad.frames);

        EXPECT_THROW(static_cast<void>(finder.step()), io::WavError);
        EXPECT_THROW(static_cast<void>(finder.step()), io::WavError);  // the same answer again

        EXPECT_FALSE(isOpen(bad.path));
        std::error_code error;
        std::filesystem::remove(bad.path, error);
        EXPECT_FALSE(error);
    }
}

TEST_F(RisesFinderTest, AFailedSearchStaysFailedEvenWhenTheFileIsThenThere) {
    const std::vector<float> samples = clicks();
    RisesFinder finder(file("late.wav"), kRate, samples.size());
    ASSERT_THROW(static_cast<void>(finder.step()), io::WavError);
    const std::filesystem::path path = write("late.wav", floatWav(samples, kRate));

    EXPECT_THROW(static_cast<void>(finder.step()), io::WavError);

    EXPECT_FALSE(isOpen(path));
}

TEST_F(RisesFinderTest, RefusesARateThatTheRisesCannotUse) {
    const std::filesystem::path path = write("a.wav", floatWav(std::vector<float>(4000, 0.1f), 4000));
    RisesFinder finder(path, 4000, 4000);

    EXPECT_THROW(static_cast<void>(finder.step()), std::invalid_argument);

    EXPECT_FALSE(isOpen(path));
    EXPECT_TRUE(std::filesystem::remove(path));
}

TEST_F(RisesFinderTest, AFileCutShortDuringTheSearchFailsAndIsClosed) {
    const std::vector<float> samples = clicks();
    const std::filesystem::path path = write("a.wav", floatWav(samples, kRate));
    RisesFinder finder(path, kRate, samples.size());
    ASSERT_FALSE(finder.step());
    std::filesystem::resize_file(path, 100);

    EXPECT_THROW(run(finder), io::WavError);

    EXPECT_FALSE(isOpen(path));
    EXPECT_TRUE(std::filesystem::remove(path));
}

}  // namespace
