#include "muffledduck/core/AudioBuffer.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <gtest/gtest.h>

#include <cstdint>
#include <filesystem>
#include <fstream>
#include <string>
#include <vector>

using namespace muffledduck;

namespace {

std::filesystem::path tempPath(const char* name) {
    return std::filesystem::temp_directory_path() / name;
}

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

}  // namespace

TEST(WavFile, FloatRoundTripIsLossless) {
    core::AudioBuffer buffer(2, 100);
    for (std::size_t i = 0; i < 100; ++i) {
        buffer.channel(0)[i] = static_cast<float>(i) / 100.0f;
        buffer.channel(1)[i] = -static_cast<float>(i) / 200.0f;
    }
    const std::filesystem::path path = tempPath("md_roundtrip.wav");
    io::writeWav(path, buffer, 44100.0);

    const io::WavData read = io::readWav(path);
    EXPECT_EQ(read.sampleRate, 44100.0);
    ASSERT_EQ(read.buffer.numChannels(), 2u);
    ASSERT_EQ(read.buffer.numFrames(), 100u);
    core::AudioBuffer copy = read.buffer;
    for (std::size_t i = 0; i < 100; ++i) {
        ASSERT_EQ(copy.channel(0)[i], buffer.channel(0)[i]);
        ASSERT_EQ(copy.channel(1)[i], buffer.channel(1)[i]);
    }
    std::filesystem::remove(path);
}

TEST(WavFile, Reads16BitPcm) {
    // Hand-built 1-channel, 16-bit file with samples {16384, -32768}.
    const unsigned char bytes[] = {
        'R', 'I', 'F', 'F', 40, 0, 0, 0, 'W', 'A', 'V', 'E', 'f', 'm', 't', ' ', 16, 0, 0, 0,
        1, 0, 1, 0, 0x44, 0xAC, 0, 0, 0x88, 0x58, 0x01, 0, 2, 0, 16, 0,
        'd', 'a', 't', 'a', 4, 0, 0, 0, 0x00, 0x40, 0x00, 0x80};
    const std::filesystem::path path = tempPath("md_pcm16.wav");
    std::ofstream(path, std::ios::binary).write(reinterpret_cast<const char*>(bytes), sizeof(bytes));

    io::WavData read = io::readWav(path);
    EXPECT_EQ(read.sampleRate, 44100.0);
    ASSERT_EQ(read.buffer.numFrames(), 2u);
    EXPECT_FLOAT_EQ(read.buffer.channel(0)[0], 0.5f);
    EXPECT_FLOAT_EQ(read.buffer.channel(0)[1], -1.0f);
    std::filesystem::remove(path);
}

TEST(WavFile, RejectsNonWavFiles) {
    const std::filesystem::path path = tempPath("md_not_a_wav.wav");
    std::ofstream(path) << "hello";
    EXPECT_THROW((void)io::readWav(path), io::WavError);
    std::filesystem::remove(path);
}

TEST(WavFileDuration, EqualsTheFramesOfAStereoFile) {
    core::AudioBuffer buffer(2, 22050);
    const std::filesystem::path path = tempPath("md_duration_stereo.wav");
    io::writeWav(path, buffer, 44100.0);

    EXPECT_DOUBLE_EQ(io::readWavDuration(path), 0.5);
    std::filesystem::remove(path);
}

TEST(WavFileDuration, ReadsA16BitFileWithOtherChunksAndAnExtensibleFormat) {
    const std::filesystem::path path = tempPath("md_duration_16bit.wav");
    writeBytes(path, wave(chunk("LIST", "odd") + chunk("fmt ", fmtBody(1, 2, 8000, 16)) +
                          chunk("data", std::string(8000, '\0'))));
    EXPECT_DOUBLE_EQ(io::readWavDuration(path), 0.25);

    const std::string extension =
        littleEndian(22, 2) + littleEndian(24, 2) + littleEndian(0, 4) + littleEndian(1, 2) + std::string(14, '\0');
    writeBytes(path,
               wave(chunk("fmt ", fmtBody(0xFFFE, 1, 1000, 24) + extension) + chunk("data", std::string(300, '\0'))));
    EXPECT_DOUBLE_EQ(io::readWavDuration(path), 0.1);
    EXPECT_EQ(io::readWav(path).buffer.numFrames(), 100u);
    std::filesystem::remove(path);
}

TEST(WavFileDuration, CountsOnlyTheSamplesPresentInATruncatedFile) {
    const std::filesystem::path path = tempPath("md_duration_truncated.wav");
    std::string bytes = wave(chunk("fmt ", fmtBody(1, 1, 1000, 16)) + chunk("data", std::string(2000, '\0')));
    bytes.resize(bytes.size() - 1000);
    writeBytes(path, bytes);

    EXPECT_DOUBLE_EQ(io::readWavDuration(path), 0.5);
    EXPECT_EQ(io::readWav(path).buffer.numFrames(), 500u);
    std::filesystem::remove(path);
}

TEST(WavFileDuration, RejectsWhatReadWavCannotRead) {
    const std::filesystem::path path = tempPath("md_duration_bad.wav");
    const std::string data = chunk("data", std::string(4, '\0'));
    const std::string fmt = chunk("fmt ", fmtBody(1, 1, 1000, 16));
    const std::vector<std::string> files{
        "hello, this is a text file",
        "",
        std::string(1000, '\0'),
        wave(""),
        wave(fmt),
        wave(data),
        wave(chunk("fmt ", fmtBody(1, 0, 1000, 16)) + data),
        wave(chunk("fmt ", fmtBody(1, 1, 0, 16)) + data),
        wave(chunk("fmt ", fmtBody(1, 1, 1000, 8)) + data),
    };
    for (const std::string& bytes : files) {
        writeBytes(path, bytes);
        EXPECT_THROW((void)io::readWavDuration(path), io::WavError);
        EXPECT_THROW((void)io::readWav(path), io::WavError);
    }
    std::filesystem::remove(path);
    EXPECT_THROW((void)io::readWavDuration(path), io::WavError);
}
