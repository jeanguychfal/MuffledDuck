#include "muffledduck/bridge/TrackSound.hpp"

#include "muffledduck/bridge/ILog.hpp"
#include "muffledduck/edit/LoudnessMeter.hpp"
#include "muffledduck/edit/Peaks.hpp"
#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/io/WavReader.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <bit>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <limits>
#include <memory>
#include <span>
#include <stdexcept>
#include <string>
#include <system_error>
#include <vector>

using namespace muffledduck;
using bridge::readLoudness;
using bridge::readTrack;
using bridge::TrackLoudness;
using bridge::TrackShape;
using edit::Edit;
using edit::EditKind;

namespace {

constexpr std::uint32_t kRate = 48000;

class FakeLog final : public bridge::ILog {
public:
    void write(bridge::LogLevel, const std::string& line) noexcept override { m_text += line + "\n"; }
    [[nodiscard]] const std::string& text() const { return m_text; }

private:
    std::string m_text;
};

/// A sweep of the whole scale, different at every frame.
std::vector<float> signal(std::size_t numFrames) {
    std::vector<float> samples(numFrames);
    for (std::size_t i = 0; i < numFrames; ++i) {
        const std::int32_t value = static_cast<std::int32_t>((i * 7919U) % 16'000'000U) - 8'000'000;
        samples[i] = static_cast<float>(value) / 8'388'608.0f;
    }
    return samples;
}

void writeSound(const std::filesystem::path& path, std::span<const float> samples, std::uint32_t rate = kRate) {
    io::WavAppender out(path, rate, io::WavAppender::Sync::OnRequest);
    out.append(samples);
}

/// A silent mono 16-bit file, its samples not written: the system gives zeros.
void writeSilence(const std::filesystem::path& path, std::uint32_t rate, std::uint64_t numFrames) {
    writeSound(path, {}, rate);
    std::fstream header(path, std::ios::binary | std::ios::in | std::ios::out);
    const auto put = [&header](std::streamoff at, std::uint64_t value, int numBytes) {
        header.seekp(at);
        for (int i = 0; i < numBytes; ++i) {
            header.put(static_cast<char>((value >> (8U * static_cast<unsigned>(i))) & 0xFFU));
        }
    };
    put(4, 36U + numFrames * 2U, 4);
    put(28, rate * 2U, 4);
    put(32, 2, 2);
    put(34, 16, 2);
    put(40, numFrames * 2U, 4);
    header.close();
    std::filesystem::resize_file(path, 44U + numFrames * 2U);
}

/// A mono 32-bit float file, as one put in the folder of the recordings.
void writeFloatSound(const std::filesystem::path& path, std::span<const float> samples) {
    std::ofstream out(path, std::ios::binary);
    const auto put = [&out](std::uint64_t value, int numBytes) {
        for (int i = 0; i < numBytes; ++i) {
            out.put(static_cast<char>((value >> (8U * static_cast<unsigned>(i))) & 0xFFU));
        }
    };
    const std::uint64_t dataSize = samples.size() * sizeof(float);
    out << "RIFF";
    put(36U + dataSize, 4);
    out << "WAVEfmt ";
    put(16, 4);
    put(3, 2);
    put(1, 2);
    put(kRate, 4);
    put(std::uint64_t{kRate} * sizeof(float), 4);
    put(sizeof(float), 2);
    put(32, 2);
    out << "data";
    put(dataSize, 4);
    for (const float sample : samples) {
        put(std::bit_cast<std::uint32_t>(sample), 4);
    }
}

/// A folder of its own for each test, removed afterwards.
class TrackSoundTest : public ::testing::Test {
protected:
    void SetUp() override {
        const std::string name = ::testing::UnitTest::GetInstance()->current_test_info()->name();
        m_folder = std::filesystem::temp_directory_path() / ("md_track_sound_" + name);
        std::filesystem::remove_all(m_folder);
        std::filesystem::create_directories(m_folder);
    }
    void TearDown() override { std::filesystem::remove_all(m_folder); }

    [[nodiscard]] std::filesystem::path file(const char* name) const { return m_folder / name; }

    std::filesystem::path m_folder;
};

/// Whether this process has `file` open. Only Linux can tell; Windows refuses to delete such a file instead.
bool isOpen(const std::filesystem::path& file) {
    std::error_code error;
    for (const auto& entry : std::filesystem::directory_iterator("/proc/self/fd", error)) {
        std::error_code linkError;
        if (std::filesystem::read_symlink(entry.path(), linkError) == std::filesystem::weakly_canonical(file)) {
            return true;
        }
    }
    return false;
}

}  // namespace

TEST_F(TrackSoundTest, GivesTheRateTheLengthsAndThePeaksOfAFile) {
    std::vector<float> samples(1000, 0.25f);
    samples[130] = -0.5f;
    writeSound(file("a.wav"), samples);

    const TrackShape shape = readTrack(file("a.wav"), {});

    EXPECT_EQ(shape.sampleRate, kRate);
    EXPECT_EQ(shape.recordedFrames, 1000U);
    EXPECT_EQ(shape.numFrames, 1000U);
    EXPECT_EQ(shape.minFrames, 2400U);
    ASSERT_EQ(shape.peaks.size(), 16U);
    EXPECT_EQ(shape.peaks[1], 0.25f);
    EXPECT_EQ(shape.peaks[2], 0.5f);
}

TEST_F(TrackSoundTest, GivesTheLengthAndPeaksOfTheEditedSound) {
    writeSound(file("a.wav"), signal(10 * kRate + 123));
    const std::vector<Edit> edits = {{EditKind::Cut, {kRate, 2 * kRate}}, {EditKind::FadeIn, {0, 3 * kRate}}};
    const std::unique_ptr<core::ISampleSource> expected =
        edit::editedSound(std::make_unique<io::WavReader>(file("a.wav")), kRate, edits);

    const TrackShape shape = readTrack(file("a.wav"), edits);

    EXPECT_EQ(shape.recordedFrames, 10U * kRate + 123U);
    EXPECT_EQ(shape.numFrames, 9U * kRate + 123U);
    EXPECT_EQ(shape.peaks.size(), (shape.numFrames + 63U) / 64U);
    EXPECT_TRUE(shape.peaks == edit::peaksOf(*expected, bridge::kFramesPerPeak));
}

TEST_F(TrackSoundTest, GivesTheLengthAndPeaksOfARepeatedSoundAndLeavesItsFileAsItWas) {
    writeSound(file("a.wav"), signal(2 * kRate));
    const std::uintmax_t size = std::filesystem::file_size(file("a.wav"));
    const std::vector<Edit> edits = {{EditKind::Repeat, {kRate / 2, kRate}, 3, kRate}, {EditKind::Cut, {kRate, 90000}}};
    const std::unique_ptr<core::ISampleSource> expected =
        edit::editedSound(std::make_unique<io::WavReader>(file("a.wav")), kRate, edits);

    const TrackShape shape = readTrack(file("a.wav"), edits);

    EXPECT_EQ(shape.recordedFrames, 2U * kRate);
    EXPECT_EQ(shape.numFrames, 2U * kRate + 3U * kRate - (90000U - kRate));
    EXPECT_TRUE(shape.peaks == edit::peaksOf(*expected, bridge::kFramesPerPeak));
    EXPECT_EQ(std::filesystem::file_size(file("a.wav")), size);
}

TEST_F(TrackSoundTest, RefusesARepeatThatDoesNotFit) {
    writeSound(file("a.wav"), signal(kRate));
    for (const Edit& refused :
         {Edit{EditKind::Repeat, {0, 24000}, 0, 24000}, Edit{EditKind::Repeat, {0, 24000}, 100, 24000},
          Edit{EditKind::Repeat, {0, 24000}, 1, 23999}, Edit{EditKind::Repeat, {0, 2399}, 1, 24000}}) {
        const std::vector<Edit> edits = {refused};
        EXPECT_THROW(static_cast<void>(readTrack(file("a.wav"), edits)), std::invalid_argument);
    }
}

TEST_F(TrackSoundTest, LeavesNoFileOpen) {
    writeSound(file("a.wav"), signal(kRate));
    writeSound(file("refused.wav"), signal(kRate));
    const std::vector<Edit> refused = {{EditKind::Cut, {0, 2399}}};

    static_cast<void>(readTrack(file("a.wav"), {}));
    EXPECT_THROW(static_cast<void>(readTrack(file("refused.wav"), refused)), std::invalid_argument);

    EXPECT_FALSE(isOpen(file("a.wav")));
    EXPECT_FALSE(isOpen(file("refused.wav")));
    EXPECT_TRUE(std::filesystem::remove(file("a.wav")));
    EXPECT_TRUE(std::filesystem::remove(file("refused.wav")));
}

TEST_F(TrackSoundTest, RefusesWhatCannotBeEditedAndTheLogHasNoPath) {
    writeSound(file("secret empty.wav"), {});
    writeSilence(file("secret long.wav"), 8000, 1861 * 8000);
    writeSilence(file("secret slow.wav"), 7999, 7999);
    writeSilence(file("secret fast.wav"), 192001, 1000);
    std::ofstream(file("secret damaged.wav")) << "not a sound";
    writeSound(file("secret stereo.wav"), signal(100));
    {
        std::fstream header(file("secret stereo.wav"), std::ios::binary | std::ios::in | std::ios::out);
        header.seekp(22);
        header.put(2);
    }
    writeSound(file("secret edited.wav"), signal(kRate));
    const std::vector<Edit> refused = {{EditKind::Trim, {0, kRate}}};
    FakeLog log;

    for (const char* name : {"secret empty.wav", "secret long.wav", "secret slow.wav", "secret fast.wav",
                             "secret damaged.wav", "secret stereo.wav", "secret missing.wav", "secret edited.wav"}) {
        const bool edited = std::string(name) == "secret edited.wav";
        try {
            static_cast<void>(readTrack(file(name), edited ? refused : std::vector<Edit>{}));
            ADD_FAILURE() << "read: " << name;
        } catch (const std::exception& error) {
            bridge::logFailure(log, "track cannot be read", error.what());
        }
    }

    EXPECT_EQ(std::count(log.text().begin(), log.text().end(), '\n'), 8);
    EXPECT_EQ(log.text().find("secret"), std::string::npos) << log.text();
    EXPECT_EQ(log.text().find(m_folder.filename().string()), std::string::npos) << log.text();
}

TEST_F(TrackSoundTest, ReadsExactly31Minutes) {
    writeSilence(file("a.wav"), 8000, 1860 * 8000);

    const TrackShape shape = readTrack(file("a.wav"), {});

    EXPECT_EQ(shape.numFrames, 1860U * 8000U);
}

TEST_F(TrackSoundTest, ReadsTheLowestAndHighestRate) {
    writeSilence(file("low.wav"), 8000, 800);
    writeSilence(file("high.wav"), 192000, 19200);

    EXPECT_EQ(readTrack(file("low.wav"), {}).sampleRate, 8000U);
    EXPECT_EQ(readTrack(file("low.wav"), {}).minFrames, 400U);
    EXPECT_EQ(readTrack(file("high.wav"), {}).sampleRate, 192000U);
    EXPECT_EQ(readTrack(file("high.wav"), {}).minFrames, 9600U);
}

TEST_F(TrackSoundTest, TakesANameWithAccentsAndAnEmoji) {
    // Escaped: MSVC would otherwise misread the source file.
    const std::filesystem::path in = m_folder / std::filesystem::path(u8"r\u00e9p\u00e9tition_\U0001F3B7.wav");
    writeSound(in, signal(kRate));

    EXPECT_EQ(readTrack(in, {}).numFrames, kRate);
}

TEST_F(TrackSoundTest, NoPeakIsInfiniteOrNotANumberWhateverAFloatFileHolds) {
    constexpr std::size_t kGroups = 40;  // longer than the shortest selection
    const float infinite = std::numeric_limits<float>::infinity();
    const float huge = std::numeric_limits<float>::max();
    std::vector<float> samples(kGroups * bridge::kFramesPerPeak, 0.25f);
    samples[1] = infinite;
    samples[bridge::kFramesPerPeak] = -infinite;
    samples[2 * bridge::kFramesPerPeak] = std::numeric_limits<float>::quiet_NaN();
    samples.back() = -huge;
    writeFloatSound(file("a.wav"), samples);
    std::vector<float> expected(kGroups, 0.25f);
    expected.back() = huge;
    const std::vector<Edit> faded = {{EditKind::FadeOut, {0, samples.size()}}};

    EXPECT_EQ(readTrack(file("a.wav"), {}).peaks, expected);
    for (const float peak : readTrack(file("a.wav"), faded).peaks) {
        EXPECT_TRUE(std::isfinite(peak)) << peak;
    }
}

TEST_F(TrackSoundTest, ReadsTheLoudnessOfTheEditedSoundAndItsRateAndLeavesItsFileAsItWas) {
    writeSound(file("a.wav"), signal(2 * 44100 + 123), 44100);
    const std::uintmax_t size = std::filesystem::file_size(file("a.wav"));
    const std::vector<Edit> edits = {
        {EditKind::Repeat, {0, 44100}, 1, 50000},
        {EditKind::Volume, {4410, 60000}, 0, 0, {{{4410, 8820}, -30.0f}, {{40000, 60000}, 18.0f}}},
    };
    std::unique_ptr<core::ISampleSource> expected =
        edit::editedSound(std::make_unique<io::WavReader>(file("a.wav")), 44100, edits);

    const TrackLoudness loudness = readLoudness(file("a.wav"), edits);

    EXPECT_EQ(loudness.sampleRate, 44100U);
    EXPECT_EQ(loudness.powers.size(), (expected->numFrames() + 440U) / 441U);
    EXPECT_TRUE(loudness.powers == edit::loudnessOf(*expected, 44100));
    EXPECT_FALSE(loudness.powers == readLoudness(file("a.wav"), {}).powers);
    EXPECT_EQ(std::filesystem::file_size(file("a.wav")), size);
    expected.reset();  // It has the file open itself.
    EXPECT_FALSE(isOpen(file("a.wav")));
    EXPECT_TRUE(std::filesystem::remove(file("a.wav")));
}

/// Put under the edits, as for readTrack: a sample that is not a number would otherwise spoil all that the filters
/// give after it.
TEST_F(TrackSoundTest, ASampleThatIsNotANumberIsSilenceForTheLoudness) {
    std::vector<float> samples(kRate, 0.25f);
    std::vector<float> silenced = samples;
    for (const std::size_t at : {std::size_t{100}, std::size_t{20000}}) {
        samples[at] = std::numeric_limits<float>::quiet_NaN();
        silenced[at] = 0.0f;
    }
    samples[300] = std::numeric_limits<float>::infinity();
    silenced[300] = 0.0f;
    writeFloatSound(file("a.wav"), samples);
    writeFloatSound(file("silenced.wav"), silenced);
    const std::vector<Edit> faded = {{EditKind::FadeOut, {0, kRate}}};

    for (const std::vector<Edit>& edits : {std::vector<Edit>{}, faded}) {
        const std::vector<float> powers = readLoudness(file("a.wav"), edits).powers;

        ASSERT_EQ(powers.size(), 100U);
        for (const float power : powers) {
            ASSERT_TRUE(std::isfinite(power));
        }
        EXPECT_TRUE(powers == readLoudness(file("silenced.wav"), edits).powers);
    }
}

TEST_F(TrackSoundTest, RefusesTheLoudnessOfWhatCannotBeReadAsReadTrackDoes) {
    writeSound(file("secret empty.wav"), {});
    writeSilence(file("secret long.wav"), 8000, 1861 * 8000);
    writeSilence(file("secret slow.wav"), 7999, 7999);
    writeSilence(file("secret fast.wav"), 192001, 1000);
    std::ofstream(file("secret damaged.wav")) << "not a sound";

    for (const char* name : {"secret empty.wav", "secret long.wav", "secret slow.wav", "secret fast.wav"}) {
        EXPECT_THROW(static_cast<void>(readLoudness(file(name), {})), std::invalid_argument) << name;
    }
    for (const char* name : {"secret damaged.wav", "secret missing.wav"}) {
        EXPECT_THROW(static_cast<void>(readLoudness(file(name), {})), std::exception) << name;
    }
    writeSound(file("a.wav"), signal(kRate));
    const std::vector<Edit> refused = {{EditKind::Volume, {0, kRate}, 0, 0, {{{0, kRate}, 19.0f}}}};
    EXPECT_THROW(static_cast<void>(readLoudness(file("a.wav"), refused)), std::invalid_argument);
    EXPECT_THROW(static_cast<void>(readTrack(file("a.wav"), refused)), std::invalid_argument);
    EXPECT_FALSE(isOpen(file("a.wav")));
}
