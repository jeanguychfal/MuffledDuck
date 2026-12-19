#include "muffledduck/core/AudioBuffer.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <gtest/gtest.h>

#include <filesystem>
#include <fstream>

using namespace muffledduck;

namespace {

std::filesystem::path tempPath(const char* name) {
    return std::filesystem::temp_directory_path() / name;
}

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
