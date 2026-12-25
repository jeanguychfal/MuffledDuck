#include "muffledduck/bridge/PitchFinder.hpp"

#include "muffledduck/io/WavFile.hpp"
#include "muffledduck/tune/PitchAnalysis.hpp"
#include "support/MelodySynth.hpp"

#include <gtest/gtest.h>

#include <array>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <limits>
#include <stdexcept>
#include <string>
#include <system_error>
#include <vector>

namespace {

namespace bridge = muffledduck::bridge;
namespace io = muffledduck::io;
namespace tune = muffledduck::tune;
using bridge::PitchFinder;
using muffledduck::test::MelodyNote;
using muffledduck::test::MemorySound;
using muffledduck::test::synthVoice;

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

/// Two joined notes, then one alone: 2 s.
std::vector<float> melody() {
    const std::array<MelodyNote, 3> notes{{{0.1, 0.6, 55.3}, {0.6, 1.1, 58.8}, {1.3, 1.9, 53.2}}};
    return synthVoice(notes, kRate, 2.0);
}

tune::PitchMap analysed(const std::vector<float>& samples, std::uint32_t sampleRate) {
    MemorySound sound(samples);
    tune::PitchAnalysis analysis(sound, sampleRate);
    while (!analysis.step()) {
    }
    return analysis.map();
}

void expectSameMap(const tune::PitchMap& found, const tune::PitchMap& wanted) {
    EXPECT_EQ(found.sampleRate, wanted.sampleRate);
    EXPECT_EQ(found.numFrames, wanted.numFrames);
    EXPECT_EQ(found.marks, wanted.marks);
    EXPECT_EQ(found.pitches, wanted.pitches);
    ASSERT_EQ(found.notes.size(), wanted.notes.size());
    for (std::size_t i = 0; i < wanted.notes.size(); ++i) {
        EXPECT_EQ(found.notes[i].firstMark, wanted.notes[i].firstMark);
        EXPECT_EQ(found.notes[i].endMark, wanted.notes[i].endMark);
        EXPECT_EQ(found.notes[i].midi, wanted.notes[i].midi);
        EXPECT_EQ(found.notes[i].joined, wanted.notes[i].joined);
    }
    EXPECT_EQ(found.clearSeconds, wanted.clearSeconds);
    EXPECT_EQ(found.soundSeconds, wanted.soundSeconds);
}

/// Steps to the end. Returns the number of steps.
int run(PitchFinder& finder) {
    int steps = 1;
    while (!finder.step()) {
        ++steps;
    }
    return steps;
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
class PitchFinderTest : public ::testing::Test {
protected:
    void SetUp() override {
        const std::string name = ::testing::UnitTest::GetInstance()->current_test_info()->name();
        m_folder = std::filesystem::temp_directory_path() / ("md_pitch_finder_" + name);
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

TEST_F(PitchFinderTest, GivesTheMapOfPitchAnalysisForTheSamplesOfTheFile) {
    const std::vector<float> samples = melody();
    const std::filesystem::path path = write("a.wav", floatWav(samples, kRate));
    const tune::PitchMap wanted = analysed(samples, kRate);
    ASSERT_EQ(wanted.notes.size(), 3U);

    PitchFinder finder(path, kRate, samples.size());
    EXPECT_TRUE(finder.map().marks.empty());
    run(finder);

    expectSameMap(finder.map(), wanted);
}

TEST_F(PitchFinderTest, ReadsASampleThatIsNotANumberAsSilence) {
    std::vector<float> samples = melody();
    for (const std::size_t at : {std::size_t{4000}, std::size_t{4001}, std::size_t{9000}}) {
        samples[at] = at == 9000 ? std::numeric_limits<float>::infinity() : std::numeric_limits<float>::quiet_NaN();
    }
    const std::filesystem::path path = write("a.wav", floatWav(samples, kRate));
    samples[4000] = samples[4001] = samples[9000] = 0.0f;

    PitchFinder finder(path, kRate, samples.size());
    run(finder);

    expectSameMap(finder.map(), analysed(samples, kRate));
}

TEST_F(PitchFinderTest, GoesByStepsAndItsPermilleNeverGoesBack) {
    const std::vector<float> samples = melody();
    PitchFinder finder(write("a.wav", floatWav(samples, kRate)), kRate, samples.size());
    EXPECT_EQ(finder.permille(), 0);

    int before = 0;
    int steps = 1;
    int between = 0;  // steps that left it above 0
    while (!finder.step()) {
        ++steps;
        EXPECT_GE(finder.permille(), before);
        EXPECT_LT(finder.permille(), 1000);
        before = finder.permille();
        between += before > 0 ? 1 : 0;
    }

    EXPECT_GE(steps, 4);  // two seconds of frames, the path and a run at least
    EXPECT_GE(between, 3);
    EXPECT_EQ(finder.permille(), 1000);
    EXPECT_TRUE(finder.step());  // and nothing more
    EXPECT_EQ(finder.permille(), 1000);
}

TEST_F(PitchFinderTest, TouchesNoFileBeforeTheFirstStepAndClosesItWithTheLast) {
    const std::vector<float> samples = melody();
    PitchFinder early(file("later.wav"), kRate, samples.size());
    const std::filesystem::path path = write("later.wav", floatWav(samples, kRate));

    ASSERT_FALSE(early.step());
#ifdef __linux__
    EXPECT_TRUE(isOpen(path));
#endif
    run(early);

    EXPECT_FALSE(isOpen(path));
    EXPECT_TRUE(std::filesystem::remove(path));
    EXPECT_EQ(early.map().notes.size(), 3U);
}

TEST_F(PitchFinderTest, ClosesTheFileOfASearchGivenUp) {
    const std::vector<float> samples = melody();
    const std::filesystem::path path = write("a.wav", floatWav(samples, kRate));
    {
        PitchFinder finder(path, kRate, samples.size());
        ASSERT_FALSE(finder.step());
    }
    EXPECT_FALSE(isOpen(path));
    EXPECT_TRUE(std::filesystem::remove(path));
}

TEST_F(PitchFinderTest, RefusesAFileThatIsMissingChangedOrNotASound) {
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
        PitchFinder finder(bad.path, bad.rate, bad.frames);

        EXPECT_THROW(static_cast<void>(finder.step()), io::WavError);
        EXPECT_THROW(static_cast<void>(finder.step()), io::WavError);  // the same answer again

        EXPECT_FALSE(isOpen(bad.path));
        std::error_code error;
        std::filesystem::remove(bad.path, error);
        EXPECT_FALSE(error);
    }
}

TEST_F(PitchFinderTest, AFailedSearchStaysFailedEvenWhenTheFileIsThenThere) {
    const std::vector<float> samples = melody();
    PitchFinder finder(file("late.wav"), kRate, samples.size());
    ASSERT_THROW(static_cast<void>(finder.step()), io::WavError);
    const std::filesystem::path path = write("late.wav", floatWav(samples, kRate));

    EXPECT_THROW(static_cast<void>(finder.step()), io::WavError);

    EXPECT_FALSE(isOpen(path));
}

TEST_F(PitchFinderTest, RefusesARateThatTheSearchCannotUse) {
    const std::filesystem::path path = write("a.wav", floatWav(std::vector<float>(4000, 0.1f), 4000));
    PitchFinder finder(path, 4000, 4000);

    EXPECT_THROW(static_cast<void>(finder.step()), std::invalid_argument);

    EXPECT_FALSE(isOpen(path));
    EXPECT_TRUE(std::filesystem::remove(path));
}

TEST_F(PitchFinderTest, AFileCutShortDuringTheSearchFailsAndIsClosed) {
    const std::vector<float> samples = melody();
    const std::filesystem::path path = write("a.wav", floatWav(samples, kRate));
    PitchFinder finder(path, kRate, samples.size());
    ASSERT_FALSE(finder.step());
    std::filesystem::resize_file(path, 100);

    EXPECT_THROW(run(finder), io::WavError);

    EXPECT_FALSE(isOpen(path));
    EXPECT_TRUE(std::filesystem::remove(path));
}

}  // namespace
