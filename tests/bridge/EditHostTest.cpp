#include "muffledduck/bridge/EditHost.hpp"

#include "muffledduck/bridge/ILog.hpp"
#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <span>
#include <string>
#include <utility>
#include <vector>

using namespace muffledduck;
using bridge::EditHost;
using edit::EditKind;
using edit::FrameRange;

namespace {

constexpr std::uint32_t kRate = 48000;
constexpr std::size_t kFrames = 25 * kRate + 123;  // more than two of the blocks of 10 s
constexpr std::size_t kBlend = 240;                // 5 ms

class FakeLog final : public bridge::ILog {
public:
    void write(bridge::LogLevel, const std::string& line) noexcept override { m_text += line + "\n"; }
    [[nodiscard]] const std::string& text() const { return m_text; }

private:
    std::string m_text;
};

/// A folder of its own for each test, removed afterwards.
class EditHostTest : public ::testing::Test {
protected:
    void SetUp() override {
        const std::string name = ::testing::UnitTest::GetInstance()->current_test_info()->name();
        m_folder = std::filesystem::temp_directory_path() / ("md_edit_host_" + name);
        std::filesystem::remove_all(m_folder);
        std::filesystem::create_directories(m_folder);
    }
    void TearDown() override { std::filesystem::remove_all(m_folder); }

    [[nodiscard]] std::filesystem::path file(const char* name) const { return m_folder / name; }

    std::filesystem::path m_folder;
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

std::vector<float> samplesOf(const std::filesystem::path& path) {
    io::WavData data = io::readWav(path);
    const std::span<float> channel = data.buffer.channel(0);
    return {channel.begin(), channel.end()};
}

std::string bytesOf(const std::filesystem::path& path) {
    std::ifstream in(path, std::ios::binary);
    return {std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>()};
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

}  // namespace

TEST_F(EditHostTest, OpensAFileAndGivesItsLengthAndPeaks) {
    std::vector<float> samples(1000, 0.25f);
    samples[130] = -0.5f;
    writeSound(file("a.wav"), samples);

    EditHost host(file("a.wav"));

    EXPECT_EQ(host.sampleRate(), kRate);
    EXPECT_EQ(host.numFrames(), 1000U);
    EXPECT_EQ(host.minFrames(), 2400U);
    const std::vector<float> peaks = host.peaks();
    ASSERT_EQ(peaks.size(), 16U);
    EXPECT_EQ(peaks[1], 0.25f);
    EXPECT_EQ(peaks[2], 0.5f);
}

TEST_F(EditHostTest, ACutIsWrittenWithTheRestUntouchedAndTheOriginalKeepsItsBytes) {
    const std::vector<float> samples = signal(kFrames);
    writeSound(file("a.wav"), samples);
    const std::string original = bytesOf(file("a.wav"));
    constexpr std::size_t kFirst = 5 * kRate + 7;
    constexpr std::size_t kEnd = 8 * kRate + 11;

    EditHost host(file("a.wav"));
    const std::vector<float> peaks = host.apply(EditKind::Cut, {kFirst, kEnd});
    host.write({0, host.numFrames()}, file("out.wav"), true);

    const std::size_t length = kFrames - (kEnd - kFirst);
    EXPECT_EQ(host.numFrames(), length);
    EXPECT_EQ(peaks.size(), (length + 63) / 64);
    const std::vector<float> written = samplesOf(file("out.wav"));
    ASSERT_EQ(written.size(), length);
    EXPECT_TRUE(std::equal(written.begin(), written.begin() + static_cast<std::ptrdiff_t>(kFirst - kBlend),
                           samples.begin()));
    EXPECT_TRUE(std::equal(written.begin() + static_cast<std::ptrdiff_t>(kFirst + kBlend), written.end(),
                           samples.begin() + static_cast<std::ptrdiff_t>(kEnd + kBlend)));
    EXPECT_EQ(bytesOf(file("a.wav")), original);
    // 24-bit mono.
    const std::string out = bytesOf(file("out.wav"));
    EXPECT_EQ(out.size(), 44 + length * 3 + (length * 3) % 2);
    EXPECT_EQ(out[34], 24);
}

TEST_F(EditHostTest, APartWrittenAloneIsThatPartOfTheWhole) {
    writeSound(file("a.wav"), signal(kFrames));
    EditHost host(file("a.wav"));
    ASSERT_FALSE(host.apply(EditKind::FadeIn, {1000, 12 * kRate}).empty());
    constexpr std::size_t kFirst = 3 * kRate + 5;
    constexpr std::size_t kEnd = 24 * kRate + 9;

    host.write({0, host.numFrames()}, file("whole.wav"), false);
    host.write({kFirst, kEnd}, file("part.wav"), false);

    const std::vector<float> whole = samplesOf(file("whole.wav"));
    const std::vector<float> part = samplesOf(file("part.wav"));
    ASSERT_EQ(part.size(), kEnd - kFirst);
    EXPECT_TRUE(std::equal(part.begin(), part.end(), whole.begin() + static_cast<std::ptrdiff_t>(kFirst)));
}

TEST_F(EditHostTest, UndoGivesBackThePeaksAndNothingToUndoIsEmpty) {
    writeSound(file("a.wav"), signal(kRate));
    EditHost host(file("a.wav"));
    const std::vector<float> before = host.peaks();
    EXPECT_TRUE(host.undo().empty());
    ASSERT_FALSE(host.apply(EditKind::Trim, {4800, 14400}).empty());
    EXPECT_EQ(host.numFrames(), 9600U);

    EXPECT_EQ(host.undo(), before);
    EXPECT_EQ(host.numFrames(), kRate);
    EXPECT_TRUE(host.undo().empty());
}

TEST_F(EditHostTest, ARefusedEditIsEmptyAndChangesNothing) {
    writeSound(file("a.wav"), signal(kRate));
    EditHost host(file("a.wav"));
    const std::vector<float> before = host.peaks();

    EXPECT_TRUE(host.apply(EditKind::Cut, {0, 2399}).empty());
    EXPECT_TRUE(host.apply(EditKind::Trim, {0, kRate}).empty());
    EXPECT_TRUE(host.apply(EditKind::Cut, {0, kRate + 1}).empty());

    EXPECT_EQ(host.numFrames(), kRate);
    EXPECT_EQ(host.peaks(), before);
    EXPECT_TRUE(host.undo().empty());
}

TEST_F(EditHostTest, RefusesWhatCannotBeEditedAndTheLogHasNoPath) {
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
    FakeLog log;

    for (const char* name : {"secret empty.wav", "secret long.wav", "secret slow.wav", "secret fast.wav",
                             "secret damaged.wav", "secret stereo.wav", "secret missing.wav"}) {
        try {
            const EditHost host(file(name));
            ADD_FAILURE() << "opened: " << name;
        } catch (const std::exception& error) {
            bridge::logFailure(log, "file cannot be edited", error.what());
        }
    }

    EXPECT_EQ(std::count(log.text().begin(), log.text().end(), '\n'), 7);
    EXPECT_EQ(log.text().find("secret"), std::string::npos) << log.text();
    EXPECT_EQ(log.text().find(m_folder.filename().string()), std::string::npos) << log.text();
}

TEST_F(EditHostTest, OpensExactly31Minutes) {
    writeSilence(file("a.wav"), 8000, 1860 * 8000);

    const EditHost host(file("a.wav"));

    EXPECT_EQ(host.numFrames(), 1860U * 8000U);
}

TEST_F(EditHostTest, OpensTheLowestAndHighestRate) {
    writeSilence(file("low.wav"), 8000, 800);
    writeSilence(file("high.wav"), 192000, 19200);

    EXPECT_EQ(EditHost(file("low.wav")).sampleRate(), 8000U);
    EXPECT_EQ(EditHost(file("high.wav")).sampleRate(), 192000U);
}

TEST_F(EditHostTest, WritingToAFolderThatDoesNotExistThrows) {
    writeSound(file("a.wav"), signal(kRate));
    EditHost host(file("a.wav"));

    EXPECT_THROW(host.write({0, kRate}, m_folder / "none" / "out.wav", true), io::WavError);
}

TEST_F(EditHostTest, WritingOutsideTheSoundThrowsAndCreatesNothing) {
    writeSound(file("a.wav"), signal(kRate));
    EditHost host(file("a.wav"));

    EXPECT_THROW(host.write({0, kRate + 1}, file("out.wav"), false), io::WavError);
    EXPECT_THROW(host.write({2, 1}, file("out.wav"), false), io::WavError);
    EXPECT_FALSE(std::filesystem::exists(file("out.wav")));
}

TEST_F(EditHostTest, AFileThatStartsToFailChangesNothing) {
    writeSound(file("a.wav"), signal(10 * kRate));
    const std::string original = bytesOf(file("a.wav"));
    EditHost host(file("a.wav"));
    ASSERT_FALSE(host.apply(EditKind::Cut, {kRate, 2 * kRate}).empty());
    const std::vector<float> peaks = host.peaks();
    const std::uint64_t length = host.numFrames();

    std::filesystem::resize_file(file("a.wav"), 44);  // the samples are gone

    EXPECT_THROW(static_cast<void>(host.apply(EditKind::Cut, {kRate, 2 * kRate})), io::WavError);
    EXPECT_EQ(host.numFrames(), length);
    EXPECT_THROW(static_cast<void>(host.undo()), io::WavError);
    EXPECT_EQ(host.numFrames(), length);

    std::ofstream(file("a.wav"), std::ios::binary) << original;  // the same file, readable again

    EXPECT_EQ(host.peaks(), peaks);
    EXPECT_FALSE(host.undo().empty());  // the one edit is still there
    EXPECT_EQ(host.numFrames(), 10 * kRate);
    EXPECT_TRUE(host.undo().empty());
}

TEST_F(EditHostTest, TakesANameWithAccentsAndAnEmoji) {
    // Escaped: MSVC would otherwise misread the source file.
    const std::filesystem::path in = m_folder / std::filesystem::path(u8"r\u00e9p\u00e9tition_\U0001F3B7.wav");
    const std::filesystem::path out = m_folder / std::filesystem::path(u8"r\u00e9p\u00e9tition_\U0001F3B7 edited.wav");
    writeSound(in, signal(kRate));

    EditHost host(in);
    host.write({0, kRate}, out, true);

    EXPECT_EQ(samplesOf(out), signal(kRate));
}
