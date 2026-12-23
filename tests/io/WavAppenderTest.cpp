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
#include <limits>
#include <numbers>
#include <optional>
#include <span>
#include <type_traits>
#include <utility>
#include <vector>

#ifdef __linux__
#include <sys/mman.h>
#include <sys/resource.h>
#include <csignal>
#endif

using namespace muffledduck;

namespace {

std::filesystem::path tempPath(const char* name) { return std::filesystem::temp_directory_path() / name; }

std::vector<float> readMono(const std::filesystem::path& path) {
    io::WavData read = io::readWav(path);
    EXPECT_EQ(read.buffer.numChannels(), 1u);
    const std::span<float> samples = read.buffer.channel(0);
    return std::vector<float>(samples.begin(), samples.end());
}

std::vector<char> readBytes(const std::filesystem::path& path) {
    std::ifstream in(path, std::ios::binary);
    return std::vector<char>(std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>());
}

std::uintmax_t wholeSize(std::size_t numFrames) { return 44U + numFrames * 3U + (numFrames * 3U) % 2U; }

static_assert(!std::is_copy_constructible_v<io::WavAppender>);
static_assert(std::is_move_constructible_v<io::WavAppender>);

}  // namespace

TEST(WavAppender, RoundTripKeepsRateLengthAndSound) {
    std::vector<float> sine(48000);
    for (std::size_t i = 0; i < sine.size(); ++i) {
        sine[i] = static_cast<float>(0.5 * std::sin(2.0 * std::numbers::pi * 440.0 * static_cast<double>(i) / 48000.0));
    }
    const std::filesystem::path path = tempPath("md_appender_roundtrip.wav");
    {
        io::WavAppender appender(path, 48000);
        appender.append(sine);
        EXPECT_EQ(appender.numFrames(), sine.size());
    }

    io::WavData read = io::readWav(path);
    EXPECT_EQ(read.sampleRate, 48000.0);
    ASSERT_EQ(read.buffer.numChannels(), 1u);
    ASSERT_EQ(read.buffer.numFrames(), sine.size());
    double largestError = 0.0;
    for (std::size_t i = 0; i < sine.size(); ++i) {
        largestError = std::max(largestError, std::abs(static_cast<double>(read.buffer.channel(0)[i]) - sine[i]));
    }
    EXPECT_LT(largestError, std::pow(10.0, -138.0 / 20.0));
    std::filesystem::remove(path);
}

TEST(WavAppender, KeepsValuesExactlyAndClampsToFullScale) {
    std::vector<float> values;
    for (int i = -32768; i < 32768; ++i) {
        values.push_back(static_cast<float>(i) / 32768.0f);
    }
    values.push_back(1.5f);
    values.push_back(-1.5f);
    values.push_back(std::numeric_limits<float>::infinity());
    values.push_back(std::numeric_limits<float>::quiet_NaN());
    const std::filesystem::path path = tempPath("md_appender_exact.wav");
    io::WavAppender(path, 48000).append(values);

    const std::vector<float> read = readMono(path);
    ASSERT_EQ(read.size(), values.size());
    for (std::size_t i = 0; i < 65536; ++i) {
        ASSERT_EQ(read[i], values[i]) << i;
    }
    EXPECT_EQ(read[65536], 8388607.0f / 8388608.0f);
    EXPECT_EQ(read[65537], -1.0f);
    EXPECT_EQ(read[65538], 8388607.0f / 8388608.0f);
    EXPECT_EQ(read[65539], 0.0f);
    std::filesystem::remove(path);
}

TEST(WavAppender, FileIsCompleteAfterEveryAppend) {
    const std::filesystem::path path = tempPath("md_appender_complete.wav");
    std::optional<io::WavAppender> appender(std::in_place, path, 44100);
    std::vector<float> expected;
    EXPECT_EQ(std::filesystem::file_size(path), wholeSize(0));
    EXPECT_TRUE(readMono(path).empty());

    for (const std::size_t length : {0U, 1U, 2U, 3U, 4801U}) {
        std::vector<float> block(length);
        for (std::size_t i = 0; i < length; ++i) {
            block[i] = static_cast<float>((expected.size() + i) % 1000U) / 1024.0f;
        }
        appender->append(block);
        expected.insert(expected.end(), block.begin(), block.end());

        EXPECT_EQ(appender->numFrames(), expected.size());
        EXPECT_EQ(std::filesystem::file_size(path), wholeSize(expected.size()));
        EXPECT_EQ(readMono(path), expected);
        EXPECT_DOUBLE_EQ(io::readWavDuration(path), static_cast<double>(expected.size()) / 44100.0);

        std::ifstream in(path, std::ios::binary);
        std::uint8_t size[4] = {};
        in.seekg(4);
        in.read(reinterpret_cast<char*>(size), sizeof(size));
        const std::uint32_t riffSize = static_cast<std::uint32_t>(size[0]) | (static_cast<std::uint32_t>(size[1]) << 8U) |
                                       (static_cast<std::uint32_t>(size[2]) << 16U) |
                                       (static_cast<std::uint32_t>(size[3]) << 24U);
        EXPECT_EQ(riffSize, wholeSize(expected.size()) - 8U);
    }
    appender.reset();  // Windows cannot delete an open file
    std::filesystem::remove(path);
}

TEST(WavAppender, ReplacesAnExistingFile) {
    const std::filesystem::path path = tempPath("md_appender_replace.wav");
    io::WavAppender(path, 48000).append(std::vector<float>(1000, 0.25f));

    {
        const io::WavAppender appender(path, 48000);
        EXPECT_EQ(appender.numFrames(), 0u);
        EXPECT_EQ(std::filesystem::file_size(path), wholeSize(0));
    }  // closed: Windows cannot delete an open file
    std::filesystem::remove(path);
}

TEST(WavAppender, AMovedAppenderGoesOnWithTheSameFile) {
    const std::filesystem::path path = tempPath("md_appender_move.wav");
    {
        io::WavAppender first(path, 48000);
        first.append(std::vector<float>{0.5f});
        io::WavAppender second(std::move(first));
        second.append(std::vector<float>{-0.5f});

        EXPECT_EQ(second.numFrames(), 2u);
        EXPECT_EQ(readMono(path), (std::vector<float>{0.5f, -0.5f}));
    }  // closed: Windows cannot delete an open file
    std::filesystem::remove(path);
}

TEST(WavAppender, OnRequestWritesTheSameBytesAsEveryAppend) {
    const std::filesystem::path synced = tempPath("md_appender_every_append.wav");
    const std::filesystem::path unsynced = tempPath("md_appender_on_request.wav");
    {
        io::WavAppender first(synced, 44100);
        io::WavAppender second(unsynced, 44100, io::WavAppender::Sync::OnRequest);
        for (const std::size_t length : {0U, 1U, 2U, 3U, 4801U}) {
            std::vector<float> block(length);
            for (std::size_t i = 0; i < length; ++i) {
                block[i] = static_cast<float>(i % 1000U) / 1024.0f;
            }
            first.append(block);
            second.append(block);
            // Readable after every append, with or without a sync.
            EXPECT_EQ(readBytes(unsynced), readBytes(synced));
        }
        second.sync();
        EXPECT_EQ(second.numFrames(), first.numFrames());
        EXPECT_EQ(readBytes(unsynced), readBytes(synced));
    }  // closed: Windows cannot delete an open file
    std::filesystem::remove(synced);
    std::filesystem::remove(unsynced);
}

TEST(WavAppender, ThrowsWhenTheFileCannotBeCreated) {
    const std::filesystem::path path = tempPath("md_no_such_directory") / "take.wav";
    EXPECT_THROW(io::WavAppender(path, 48000), io::WavError);
    EXPECT_THROW(io::WavAppender(tempPath("md_appender_rate.wav"), 0), io::WavError);
}

#ifdef __linux__
TEST(WavAppender, AFailedWriteLeavesThePreviousAppends) {
    const std::filesystem::path path = tempPath("md_appender_full.wav");
    io::WavAppender appender(path, 48000);
    const std::vector<float> first(1001, 0.25f);
    appender.append(first);

    rlimit previous{};
    ASSERT_EQ(getrlimit(RLIMIT_FSIZE, &previous), 0);
    rlimit limited = previous;
    limited.rlim_cur = 100000;
    void (*previousHandler)(int) = std::signal(SIGXFSZ, SIG_IGN);
    ASSERT_EQ(setrlimit(RLIMIT_FSIZE, &limited), 0);

    EXPECT_THROW(appender.append(std::vector<float>(48000, 0.5f)), io::WavError);

    ASSERT_EQ(setrlimit(RLIMIT_FSIZE, &previous), 0);
    std::signal(SIGXFSZ, previousHandler);
    EXPECT_EQ(appender.numFrames(), first.size());
    EXPECT_EQ(readMono(path), first);
    std::filesystem::remove(path);
}

TEST(WavAppender, SyncsOnlyOnRequestWhenAsked) {
    // /dev/null takes every write and refuses to be synced, so a sync shows as an error.
    EXPECT_THROW(io::WavAppender("/dev/null", 48000), io::WavError);
    io::WavAppender appender("/dev/null", 48000, io::WavAppender::Sync::OnRequest);
    EXPECT_NO_THROW(appender.append(std::vector<float>{0.5f}));
    EXPECT_EQ(appender.numFrames(), 1u);
    EXPECT_THROW(appender.sync(), io::WavError);
}

TEST(WavAppender, RefusesToGrowAbove2Gb) {
    // Address space only: the appender must refuse before it reads a sample.
    const std::size_t numSamples = (std::size_t{1} << 31) / 3U;
    void* memory =
        mmap(nullptr, numSamples * sizeof(float), PROT_READ, MAP_PRIVATE | MAP_ANONYMOUS | MAP_NORESERVE, -1, 0);
    ASSERT_NE(memory, MAP_FAILED);
    const std::filesystem::path path = tempPath("md_appender_2gb.wav");
    io::WavAppender appender(path, 48000);
    appender.append(std::vector<float>{0.5f});

    const std::span<const float> tooLong(static_cast<const float*>(memory), numSamples);
    EXPECT_THROW(appender.append(tooLong), io::WavError);

    EXPECT_EQ(appender.numFrames(), 1u);
    EXPECT_EQ(std::filesystem::file_size(path), wholeSize(1));
    munmap(memory, numSamples * sizeof(float));
    std::filesystem::remove(path);
}
#endif
