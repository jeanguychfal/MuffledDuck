#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/io/WavFile.hpp"
#include "muffledduck/io/WavReader.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <span>
#include <string>
#include <type_traits>
#include <vector>

using namespace muffledduck;

namespace {

static_assert(std::is_base_of_v<core::ISampleSource, io::WavReader>);

constexpr std::size_t kNumFrames = 200003;  // more than three of the largest blocks, and odd

std::filesystem::path tempPath(const char* name) { return std::filesystem::temp_directory_path() / name; }

void writeBytes(const std::filesystem::path& path, const std::string& bytes) {
    std::ofstream(path, std::ios::binary).write(bytes.data(), static_cast<std::streamsize>(bytes.size()));
}

std::string littleEndian(std::uint32_t value, int numBytes) {
    std::string result;
    for (int i = 0; i < numBytes; ++i) {
        result += static_cast<char>((value >> (8U * static_cast<unsigned>(i))) & 0xFFU);
    }
    return result;
}

std::string chunk(const std::string& id, const std::string& body) {
    const std::string pad(body.size() % 2U, '\0');
    return id + littleEndian(static_cast<std::uint32_t>(body.size()), 4) + body + pad;
}

std::string fmtBody(std::uint16_t format, std::uint16_t channels, std::uint32_t rate, std::uint16_t bits) {
    const std::uint32_t blockAlign = channels * (bits / 8U);
    return littleEndian(format, 2) + littleEndian(channels, 2) + littleEndian(rate, 4) +
           littleEndian(rate * blockAlign, 4) + littleEndian(blockAlign, 2) + littleEndian(bits, 2);
}

std::string wave(const std::string& chunks) { return chunk("RIFF", "WAVE" + chunks); }

/// Samples that differ from one frame to the next, over the whole range of the format.
std::string samples(std::uint16_t bits, std::size_t numFrames) {
    std::string result;
    for (std::size_t i = 0; i < numFrames; ++i) {
        const std::uint32_t scrambled = static_cast<std::uint32_t>(i) * 2654435761U;
        if (bits == 32) {
            const float value = static_cast<float>(static_cast<std::int32_t>(scrambled)) / 2147483648.0f;
            std::uint32_t raw = 0;
            std::memcpy(&raw, &value, sizeof(raw));
            result += littleEndian(raw, 4);
        } else {
            result += littleEndian(scrambled >> (32U - bits), bits / 8);
        }
    }
    return result;
}

std::vector<float> readInBlocks(io::WavReader& reader, std::uint64_t first, std::size_t length, std::size_t blockSize) {
    std::vector<float> result(length);
    const std::span<float> out(result);
    for (std::size_t done = 0; done < length; done += blockSize) {
        reader.read(first + done, out.subspan(done, std::min(blockSize, length - done)));
    }
    return result;
}

/// The file has an extra chunk of odd size before the data.
void expectSameAsReadWav(std::uint16_t format, std::uint16_t bits, const char* name) {
    const std::filesystem::path path = tempPath(name);
    writeBytes(path, wave(chunk("fmt ", fmtBody(format, 1, 44100, bits)) + chunk("LIST", "odd") +
                          chunk("data", samples(bits, kNumFrames))));
    io::WavData whole = io::readWav(path);
    const std::span<const float> expected = whole.buffer.channel(0);
    ASSERT_EQ(expected.size(), kNumFrames);
    {
        io::WavReader reader(path);
        EXPECT_EQ(reader.sampleRate(), 44100u);
        ASSERT_EQ(reader.numFrames(), kNumFrames);

        for (const std::size_t blockSize : {1U, 1000U, 65536U}) {
            // Enough frames for a few blocks of each size, without a million reads of one frame.
            const std::size_t length = std::min<std::size_t>(kNumFrames, blockSize * 3U + 5U);
            for (const std::size_t first : {kNumFrames - length, std::size_t{0}, (kNumFrames - length) / 2U}) {
                const std::vector<float> read = readInBlocks(reader, first, length, blockSize);
                EXPECT_TRUE(std::equal(read.begin(), read.end(), expected.begin() + static_cast<std::ptrdiff_t>(first)))
                    << "block " << blockSize << ", first " << first;
            }
        }
    }  // closed: Windows cannot delete an open file
    std::filesystem::remove(path);
}

}  // namespace

TEST(WavReader, Reads16BitLikeReadWav) { expectSameAsReadWav(1, 16, "md_reader_16.wav"); }

TEST(WavReader, Reads24BitLikeReadWav) { expectSameAsReadWav(1, 24, "md_reader_24.wav"); }

TEST(WavReader, ReadsFloatLikeReadWav) { expectSameAsReadWav(3, 32, "md_reader_float.wav"); }

TEST(WavReader, ReadsAnExtensibleFormatAndOnlyTheSamplesPresent) {
    const std::filesystem::path path = tempPath("md_reader_extensible.wav");
    const std::string extension =
        littleEndian(22, 2) + littleEndian(24, 2) + littleEndian(0, 4) + littleEndian(1, 2) + std::string(14, '\0');
    std::string bytes =
        wave(chunk("fmt ", fmtBody(0xFFFE, 1, 48000, 24) + extension) + chunk("data", samples(24, 100)));
    bytes.resize(bytes.size() - 149);  // cut in the middle of a sample
    writeBytes(path, bytes);
    {
        io::WavReader reader(path);
        ASSERT_EQ(reader.numFrames(), 50u);
        io::WavData whole = io::readWav(path);
        const std::span<const float> expected = whole.buffer.channel(0);
        EXPECT_EQ(readInBlocks(reader, 0, 50, 7), std::vector<float>(expected.begin(), expected.end()));
    }
    std::filesystem::remove(path);
}

TEST(WavReader, RefusesAReadOutsideTheSoundAndGoesOn) {
    const std::filesystem::path path = tempPath("md_reader_outside.wav");
    writeBytes(path, wave(chunk("fmt ", fmtBody(1, 1, 8000, 16)) + chunk("data", samples(16, 10))));
    {
        io::WavReader reader(path);
        std::vector<float> out(4, 2.0f);
        EXPECT_THROW(reader.read(7, out), io::WavError);
        EXPECT_THROW(reader.read(11, {}), io::WavError);
        EXPECT_EQ(out, std::vector<float>(4, 2.0f));
        EXPECT_NO_THROW(reader.read(10, {}));
        EXPECT_NO_THROW(reader.read(6, out));
    }
    std::filesystem::remove(path);
}

TEST(WavReader, ThrowsWhenTheFileShrinksAndGoesOn) {
    const std::filesystem::path path = tempPath("md_reader_shrunk.wav");
    writeBytes(path, wave(chunk("fmt ", fmtBody(1, 1, 8000, 16)) + chunk("data", samples(16, 100000))));
    {
        io::WavReader reader(path);
        std::vector<float> out(1000);
        std::filesystem::resize_file(path, 44 + 2000);
        EXPECT_THROW(reader.read(99000, out), io::WavError);
        EXPECT_NO_THROW(reader.read(0, out));
    }
    std::filesystem::remove(path);
}

TEST(WavReader, AcceptsAFileWithoutSamples) {
    const std::filesystem::path path = tempPath("md_reader_no_sound.wav");
    writeBytes(path, wave(chunk("fmt ", fmtBody(1, 1, 8000, 16)) + chunk("data", "")));
    {
        const io::WavReader reader(path);
        EXPECT_EQ(reader.numFrames(), 0u);
    }
    std::filesystem::remove(path);
}

TEST(WavReader, RefusesStereoTruncatedEmptyAndUnsupportedFiles) {
    const std::filesystem::path path = tempPath("md_reader_bad.wav");
    const std::string fmt = chunk("fmt ", fmtBody(1, 1, 1000, 16));
    const std::string data = chunk("data", std::string(4, '\0'));
    const std::string whole = wave(fmt + data);
    std::vector<std::string> files{
        "",
        "hello, this is a text file",
        std::string(1000, '\0'),
        wave(""),
        wave(fmt),
        wave(data),
        wave(chunk("fmt ", fmtBody(1, 2, 1000, 16)) + data),
        wave(chunk("fmt ", fmtBody(1, 0, 1000, 16)) + data),
        wave(chunk("fmt ", fmtBody(1, 1, 0, 16)) + data),
        wave(chunk("fmt ", fmtBody(1, 1, 1000, 8)) + data),
        wave(chunk("fmt ", fmtBody(1, 1, 1000, 0)) + data),
    };
    // Cut anywhere before the samples.
    for (std::size_t length = 1; length < whole.size() - 4; ++length) {
        files.push_back(whole.substr(0, length));
    }
    for (const std::string& bytes : files) {
        writeBytes(path, bytes);
        EXPECT_THROW(io::WavReader{path}, io::WavError) << bytes.size() << " bytes";
    }
    std::filesystem::remove(path);
    EXPECT_THROW(io::WavReader{path}, io::WavError);
}

TEST(WavReader, ReadsBackEvery24BitValueOfAnAppender) {
    constexpr std::int32_t kLowest = -(1 << 23);
    constexpr std::size_t kValues = std::size_t{1} << 24;
    constexpr std::size_t kBlock = 65536;
    const auto value = [](std::size_t i) {
        return static_cast<float>(kLowest + static_cast<std::int32_t>(i)) / 8388608.0f;
    };
    const std::filesystem::path path = tempPath("md_reader_all_values.wav");
    std::vector<float> block(kBlock);
    {
        io::WavAppender appender(path, 48000, io::WavAppender::Sync::OnRequest);
        for (std::size_t first = 0; first < kValues; first += kBlock) {
            for (std::size_t i = 0; i < kBlock; ++i) {
                block[i] = value(first + i);
            }
            appender.append(block);
        }
    }
    {
        io::WavReader reader(path);
        ASSERT_EQ(reader.numFrames(), kValues);
        std::size_t differences = 0;
        for (std::size_t first = 0; first < kValues; first += kBlock) {
            reader.read(first, block);
            for (std::size_t i = 0; i < kBlock; ++i) {
                if (block[i] != value(first + i)) {
                    ++differences;
                }
            }
        }
        EXPECT_EQ(differences, 0u);
    }
    std::filesystem::remove(path);
}
