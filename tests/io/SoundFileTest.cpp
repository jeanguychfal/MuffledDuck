#include "muffledduck/io/SoundStream.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <numbers>
#include <string>
#include <vector>

using namespace muffledduck;

namespace {

constexpr std::uint32_t kRate = 48000;

std::filesystem::path sound(const char* name) { return std::filesystem::path(MD_SOUNDS_DIR) / name; }

std::string bytesOf(const std::filesystem::path& path) {
    std::ifstream in(path, std::ios::binary);
    return {std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>()};
}

std::string littleEndian(std::uint64_t value, int numBytes) {
    std::string result;
    for (int i = 0; i < numBytes; ++i) {
        result += static_cast<char>((value >> (8U * static_cast<unsigned>(i))) & 0xFFU);
    }
    return result;
}

/// The bytes of one sample of a WAV: PCM of 16 or 24 bits, or float of 32.
std::string sampleBytes(float value, int bits) {
    if (bits == 32) {
        std::uint32_t raw = 0;
        std::memcpy(&raw, &value, sizeof(raw));
        return littleEndian(raw, 4);
    }
    const float scale = bits == 16 ? 32768.0f : 8388608.0f;
    return littleEndian(static_cast<std::uint32_t>(std::lround(value * scale)), bits / 8);
}

/// `statedSize` is what the data chunk claims; negative: its real size.
std::string wav(const std::string& data, int bits, std::uint16_t channels, std::int64_t statedSize = -1) {
    const std::uint32_t blockAlign = channels * static_cast<std::uint32_t>(bits / 8);
    const std::uint64_t size = statedSize < 0 ? data.size() : static_cast<std::uint64_t>(statedSize);
    return "RIFF" + littleEndian(36U + data.size(), 4) + "WAVEfmt " + littleEndian(16, 4) +
           littleEndian(bits == 32 ? 3 : 1, 2) + littleEndian(channels, 2) + littleEndian(kRate, 4) +
           littleEndian(std::uint64_t{kRate} * blockAlign, 4) + littleEndian(blockAlign, 2) +
           littleEndian(static_cast<std::uint64_t>(bits), 2) + "data" + littleEndian(size, 4) + data;
}

/// Frame i of channel c, exact in every format.
float valueAt(std::size_t frame, std::size_t channel) {
    return static_cast<float>(static_cast<int>((frame * 37U + channel * 1001U) % 2000U) - 1000) / 32768.0f;
}

std::string frames(std::size_t numFrames, int bits, std::size_t channels) {
    std::string data;
    for (std::size_t frame = 0; frame < numFrames; ++frame) {
        for (std::size_t channel = 0; channel < channels; ++channel) {
            data += sampleBytes(valueAt(frame, channel), bits);
        }
    }
    return data;
}

std::vector<float> readAll(io::ISoundStream& stream) {
    std::vector<float> all;
    std::vector<float> block(1000U * stream.numChannels() + 1U);  // not a whole number of frames
    for (;;) {
        const std::size_t count = stream.read(block);
        if (count == 0) {
            return all;
        }
        all.insert(all.end(), block.begin(), block.begin() + static_cast<std::ptrdiff_t>(count * stream.numChannels()));
    }
}

/// From the rising zero crossings of the middle of the sound, where an MP3 has no edge.
double frequencyOf(const std::vector<float>& samples, std::size_t channels, double rate) {
    const std::size_t numFrames = samples.size() / channels;
    double first = -1.0;
    double last = -1.0;
    int periods = -1;
    for (std::size_t i = numFrames / 10; i + 1 < numFrames * 9 / 10; ++i) {
        const double a = static_cast<double>(samples[i * channels]);
        const double b = static_cast<double>(samples[(i + 1) * channels]);
        if (a < 0.0 && b >= 0.0) {
            last = static_cast<double>(i) + a / (a - b);
            first = first < 0.0 ? last : first;
            ++periods;
        }
    }
    return periods * rate / (last - first);
}

/// A folder of its own for each test, removed afterwards.
class SoundFileTest : public ::testing::Test {
protected:
    void SetUp() override {
        const std::string name = ::testing::UnitTest::GetInstance()->current_test_info()->name();
        m_folder = std::filesystem::temp_directory_path() / ("md_sound_file_" + name);
        std::filesystem::remove_all(m_folder);
        std::filesystem::create_directories(m_folder);
    }
    void TearDown() override { std::filesystem::remove_all(m_folder); }

    std::filesystem::path write(const std::filesystem::path& name, const std::string& bytes) const {
        const std::filesystem::path path = m_folder / name;
        std::ofstream(path, std::ios::binary).write(bytes.data(), static_cast<std::streamsize>(bytes.size()));
        return path;
    }

    std::filesystem::path m_folder;
};

/// Bytes without any pattern, the same at every run.
std::string noise(std::size_t size) {
    std::string result;
    std::uint32_t state = 12345;
    for (std::size_t i = 0; i < size; ++i) {
        state ^= state << 13U;
        state ^= state >> 17U;
        state ^= state << 5U;
        result += static_cast<char>(state >> 24U);
    }
    return result;
}

/// The frames of an MP3 without the ID3v2 tag that FFmpeg writes before them.
std::string withoutId3v2(const std::string& mp3) {
    std::size_t size = 0;
    for (std::size_t i = 6; i < 10; ++i) {
        size = size * 128U + static_cast<std::uint8_t>(mp3[i]);
    }
    return mp3.substr(10U + size);
}

}  // namespace

TEST_F(SoundFileTest, Mp3AndFlacGiveTheToneOfOneSecond) {
    for (const char* name : {"tone.mp3", "tone.flac"}) {
        SCOPED_TRACE(name);
        const std::unique_ptr<io::ISoundStream> stream = io::openSoundFile(sound(name));
        ASSERT_NE(stream, nullptr);
        EXPECT_EQ(stream->sampleRate(), 44100U);
        EXPECT_EQ(stream->numChannels(), 2U);
        EXPECT_NEAR(static_cast<double>(stream->expectedFrames()), 44100.0, 4410.0);

        const std::vector<float> samples = readAll(*stream);

        EXPECT_NEAR(static_cast<double>(samples.size() / 2U), 44100.0, 4410.0);
        const double cents = 1200.0 * std::log2(frequencyOf(samples, 2, 44100.0) / 440.0);
        EXPECT_NEAR(cents, 0.0, 1.0);
    }
}

TEST_F(SoundFileTest, WavOfEveryFormatGivesItsSamples) {
    for (const int bits : {16, 24, 32}) {
        for (const std::uint16_t channels : {std::uint16_t{1}, std::uint16_t{2}, std::uint16_t{6}}) {
            SCOPED_TRACE(std::to_string(bits) + " bits, " + std::to_string(channels) + " channels");
            const std::unique_ptr<io::ISoundStream> stream =
                io::openSoundFile(write("a.wav", wav(frames(2500, bits, channels), bits, channels)));
            ASSERT_NE(stream, nullptr);
            EXPECT_EQ(stream->sampleRate(), kRate);
            EXPECT_EQ(stream->numChannels(), channels);
            EXPECT_EQ(stream->expectedFrames(), 2500U);

            const std::vector<float> samples = readAll(*stream);

            ASSERT_EQ(samples.size(), 2500U * channels);
            for (std::size_t i = 0; i < samples.size(); ++i) {
                ASSERT_EQ(samples[i], valueAt(i / channels, i % channels)) << "sample " << i;
            }
        }
    }
}

TEST_F(SoundFileTest, LooksAtTheContentNeverAtTheName) {
    const std::unique_ptr<io::ISoundStream> wavNamedMp3 =
        io::openSoundFile(write("a.mp3", wav(frames(100, 16, 1), 16, 1)));
    const std::unique_ptr<io::ISoundStream> flacNamedWav =
        io::openSoundFile(write("b.wav", bytesOf(sound("tone.flac"))));
    const std::unique_ptr<io::ISoundStream> mp3WithoutEnding =
        io::openSoundFile(write("c", bytesOf(sound("tone.mp3"))));

    ASSERT_NE(wavNamedMp3, nullptr);
    EXPECT_EQ(wavNamedMp3->sampleRate(), kRate);
    ASSERT_NE(flacNamedWav, nullptr);
    EXPECT_EQ(flacNamedWav->sampleRate(), 44100U);
    ASSERT_NE(mp3WithoutEnding, nullptr);
    EXPECT_EQ(mp3WithoutEnding->sampleRate(), 44100U);
}

TEST_F(SoundFileTest, TakesANameWithAccentsAndAnEmoji) {
    const std::filesystem::path name(u8"\u00e9t\u00e9 \U0001F986.wav");

    EXPECT_NE(io::openSoundFile(write(name, wav(frames(100, 16, 1), 16, 1))), nullptr);
}

TEST_F(SoundFileTest, RefusesWhatIsNotASound) {
    const std::string m4a = littleEndian(0x20000000, 4) + "ftypM4A " + std::string(4, '\0') + "M4A mp42isom" +
                            std::string(4, '\0') + noise(4000);
    const std::string ogg =
        std::string("OggS\x00\x02", 6) + std::string(8, '\0') + noise(12) + "\x01\x1e\x01vorbis" + noise(4000);
    std::string text;
    for (int i = 0; i < 500; ++i) {
        text += "A line of text, number " + std::to_string(i) + ".\n";
    }

    EXPECT_EQ(io::openSoundFile(write("text.wav", text)), nullptr);
    EXPECT_EQ(io::openSoundFile(write("picture.mp3", "\x89PNG\r\n\x1a\n" + noise(200000))), nullptr);
    EXPECT_EQ(io::openSoundFile(write("empty.flac", "")), nullptr);
    EXPECT_EQ(io::openSoundFile(write("a.m4a", m4a)), nullptr);
    EXPECT_EQ(io::openSoundFile(write("a.ogg", ogg)), nullptr);
    EXPECT_EQ(io::openSoundFile(m_folder / "missing.wav"), nullptr);
    EXPECT_EQ(io::openSoundFile(m_folder), nullptr);
}

TEST_F(SoundFileTest, AWavCutShortStatesTheLengthOfItsHeader) {
    for (const int bits : {16, 24, 32}) {
        SCOPED_TRACE(bits);
        std::string bytes = wav(frames(1000, bits, 2), bits, 2);
        bytes.resize(44U + 600U * 2U * static_cast<std::size_t>(bits / 8) + 1U);

        const std::unique_ptr<io::ISoundStream> stream = io::openSoundFile(write("a.wav", bytes));

        ASSERT_NE(stream, nullptr);
        EXPECT_EQ(stream->expectedFrames(), 1000U);
        EXPECT_EQ(readAll(*stream).size(), 1200U);
    }
}

TEST_F(SoundFileTest, AWavThatDoesNotKnowItsEndStatesNoLength) {
    for (const std::int64_t stated : {std::int64_t{0x7FFFF000}, std::int64_t{0xFFFFFFFF}}) {
        SCOPED_TRACE(stated);
        const std::unique_ptr<io::ISoundStream> stream =
            io::openSoundFile(write("a.wav", wav(frames(1000, 16, 1), 16, 1, stated)));

        ASSERT_NE(stream, nullptr);
        EXPECT_EQ(stream->expectedFrames(), 0U);
        EXPECT_EQ(readAll(*stream).size(), 1000U);
    }
}

TEST_F(SoundFileTest, AWavThatStatesALengthOfZeroGivesNothing) {
    const std::unique_ptr<io::ISoundStream> stream =
        io::openSoundFile(write("a.wav", wav(frames(1000, 16, 1), 16, 1, 0)));

    ASSERT_NE(stream, nullptr);
    EXPECT_EQ(stream->expectedFrames(), 0U);
    EXPECT_TRUE(readAll(*stream).empty());
}

TEST_F(SoundFileTest, AnMp3AndAFlacCutShortStateTheirWholeLength) {
    for (const char* name : {"long.mp3", "long.flac"}) {
        SCOPED_TRACE(name);
        std::string bytes = bytesOf(sound(name));
        bytes.resize(bytes.size() * 93U / 100U);

        const std::unique_ptr<io::ISoundStream> stream = io::openSoundFile(write("cut", bytes));

        ASSERT_NE(stream, nullptr);
        EXPECT_NEAR(static_cast<double>(stream->expectedFrames()), 64000.0, 1200.0);
        const std::size_t numRead = readAll(*stream).size();
        EXPECT_LT(numRead, 64000U - 4000U);
        EXPECT_GE(numRead, 64000U * 9U / 10U);
    }
}

TEST_F(SoundFileTest, ASpanWithoutRoomForAFrameReadsNothing) {
    const std::unique_ptr<io::ISoundStream> stream = io::openSoundFile(write("a.wav", wav(frames(100, 16, 2), 16, 2)));
    ASSERT_NE(stream, nullptr);
    float one = 0.0f;

    EXPECT_EQ(stream->read({&one, 1}), 0U);
    EXPECT_EQ(readAll(*stream).size(), 200U);
}

TEST_F(SoundFileTest, TakesAnMp3WithAndWithoutTagsAndAfterZeros) {
    for (const char* name : {"tone.mp3", "long.mp3"}) {  // MPEG 1 and MPEG 2.5
        SCOPED_TRACE(name);
        const std::string tagged = bytesOf(sound(name));
        ASSERT_EQ(tagged.substr(0, 3), "ID3");
        const std::string bare = withoutId3v2(tagged);
        const std::string id3v1 = "TAG" + std::string(125, ' ');

        for (const std::string& bytes :
             {bare, bare + id3v1, std::string(100'000, '\0') + bare, std::string(3, '\0') + tagged}) {
            EXPECT_NE(io::openSoundFile(write("a.mp3", bytes)), nullptr);
        }
    }
}

TEST_F(SoundFileTest, RefusesAnMp3ThatDoesNotStartAsOne) {
    const std::string bare = withoutId3v2(bytesOf(sound("tone.mp3")));
    const std::string header = bare.substr(0, 4);

    // A program or a data file in which the decoder would find frames further on.
    EXPECT_EQ(io::openSoundFile(write("a.mp3",
                                      "\x7f"
                                      "ELF" +
                                          noise(3000) + bare)),
              nullptr);
    // A header at the start that no other one follows.
    EXPECT_EQ(io::openSoundFile(write("b.mp3", header + noise(3000) + bare)), nullptr);
    EXPECT_EQ(io::openSoundFile(write("c.mp3", header)), nullptr);
    EXPECT_EQ(io::openSoundFile(write("d.mp3", std::string(100'000, '\0'))), nullptr);
}

TEST_F(SoundFileTest, RefusesFlacInsideOgg) {
    ASSERT_EQ(bytesOf(sound("tone.oga")).substr(0, 4), "OggS");

    EXPECT_EQ(io::openSoundFile(sound("tone.oga")), nullptr);
}
