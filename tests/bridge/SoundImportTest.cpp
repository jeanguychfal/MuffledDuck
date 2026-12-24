#include "muffledduck/bridge/SoundImport.hpp"

#include "muffledduck/io/WavFile.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <limits>
#include <memory>
#include <span>
#include <string>
#include <utility>
#include <vector>

using namespace muffledduck;
using bridge::SoundImport;
using Step = SoundImport::Step;

namespace {

constexpr std::uint32_t kRate = 8000;

/// What a FakeStream is made of.
struct Spec {
    std::uint32_t sampleRate = kRate;
    std::uint32_t channels = 1;
    std::uint64_t stated = 0;
    std::uint64_t present = 0;
    bool damaged = false;                ///< After `present`, read() throws instead of ending.
    std::vector<float> frame = {0.25f};  ///< The samples of every frame, one per channel.
    std::size_t* largestRead = nullptr;  ///< Of the spans given to read(), in samples.
    std::size_t atMost = 1'000'000'000;  ///< Frames given by one read().
};

class FakeStream final : public io::ISoundStream {
public:
    explicit FakeStream(Spec spec) : m_spec(std::move(spec)) {}
    [[nodiscard]] std::uint32_t sampleRate() const noexcept override { return m_spec.sampleRate; }
    [[nodiscard]] std::uint32_t numChannels() const noexcept override { return m_spec.channels; }
    [[nodiscard]] std::uint64_t expectedFrames() const noexcept override { return m_spec.stated; }

    [[nodiscard]] std::size_t read(std::span<float> interleaved) override {
        if (m_spec.largestRead != nullptr) {
            *m_spec.largestRead = std::max(*m_spec.largestRead, interleaved.size());
        }
        const std::size_t count = static_cast<std::size_t>(std::min<std::uint64_t>(
            std::min<std::size_t>(interleaved.size() / m_spec.channels, m_spec.atMost), m_spec.present - m_given));
        if (count == 0 && m_spec.damaged) {
            throw io::SoundError("damaged");
        }
        for (std::size_t i = 0; i < count * m_spec.channels; ++i) {
            interleaved[i] = m_spec.frame[i % m_spec.channels];
        }
        m_given += count;
        return count;
    }

private:
    Spec m_spec;
    std::uint64_t m_given = 0;
};

std::string bytesOf(const std::filesystem::path& path) {
    std::ifstream in(path, std::ios::binary);
    return {std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>()};
}

std::vector<float> samplesOf(const std::filesystem::path& path) {
    io::WavData data = io::readWav(path);
    const std::span<float> channel = data.buffer.channel(0);
    return {channel.begin(), channel.end()};
}

Step run(SoundImport& import) {
    Step step = Step::More;
    while (step == Step::More) {
        step = import.step();
    }
    return step;
}

std::string littleEndian(std::uint64_t value, int numBytes) {
    std::string result;
    for (int i = 0; i < numBytes; ++i) {
        result += static_cast<char>((value >> (8U * static_cast<unsigned>(i))) & 0xFFU);
    }
    return result;
}

/// A PCM WAV at 48 kHz of 16 or 24 bits, from the integers of its samples.
std::string wav(const std::vector<std::int32_t>& values, int bits, std::uint16_t channels) {
    std::string data;
    for (const std::int32_t value : values) {
        data += littleEndian(static_cast<std::uint32_t>(value), bits / 8);
    }
    const std::uint32_t blockAlign = channels * static_cast<std::uint32_t>(bits / 8);
    return "RIFF" + littleEndian(36U + data.size(), 4) + "WAVEfmt " + littleEndian(16, 4) + littleEndian(1, 2) +
           littleEndian(channels, 2) + littleEndian(48000, 4) + littleEndian(std::uint64_t{48000} * blockAlign, 4) +
           littleEndian(blockAlign, 2) + littleEndian(static_cast<std::uint64_t>(bits), 2) + "data" +
           littleEndian(data.size(), 4) + data;
}

/// Integers over the whole range of the format.
std::vector<std::int32_t> sweep(std::size_t count, int bits) {
    const std::int64_t range = std::int64_t{1} << static_cast<unsigned>(bits);
    std::vector<std::int32_t> values(count);
    for (std::size_t i = 0; i < count; ++i) {
        values[i] = static_cast<std::int32_t>(
            static_cast<std::int64_t>((i * 2654435761U) % static_cast<std::uint64_t>(range)) - range / 2);
    }
    return values;
}

/// A folder of its own for each test, removed afterwards.
class SoundImportTest : public ::testing::Test {
protected:
    void SetUp() override {
        const std::string name = ::testing::UnitTest::GetInstance()->current_test_info()->name();
        m_folder = std::filesystem::temp_directory_path() / ("md_sound_import_" + name);
        std::filesystem::remove_all(m_folder);
        std::filesystem::create_directories(m_folder);
    }
    void TearDown() override { std::filesystem::remove_all(m_folder); }

    [[nodiscard]] std::filesystem::path file(const char* name) const { return m_folder / name; }
    [[nodiscard]] std::filesystem::path target() const { return file("out.wav"); }

    [[nodiscard]] SoundImport importOf(Spec spec) const {
        return SoundImport(std::make_unique<FakeStream>(std::move(spec)), target());
    }

    std::filesystem::path write(const char* name, const std::string& bytes) const {
        std::ofstream(file(name), std::ios::binary).write(bytes.data(), static_cast<std::streamsize>(bytes.size()));
        return file(name);
    }

    std::filesystem::path m_folder;
};

}  // namespace

TEST_F(SoundImportTest, AMono16Or24BitWavKeepsItsSamples) {
    for (const int bits : {16, 24}) {
        SCOPED_TRACE(bits);
        const std::vector<std::int32_t> values = sweep(100'001, bits);
        const std::filesystem::path source = write("in.wav", wav(values, bits, 1));
        const std::string before = bytesOf(source);
        std::unique_ptr<io::ISoundStream> stream = io::openSoundFile(source);
        ASSERT_NE(stream, nullptr);
        SoundImport import(std::move(stream), target());

        ASSERT_EQ(run(import), Step::Done);

        const std::vector<float> out = samplesOf(target());
        ASSERT_EQ(out.size(), values.size());
        const float scale = bits == 16 ? 32768.0f : 8388608.0f;
        for (std::size_t i = 0; i < out.size(); ++i) {
            ASSERT_EQ(out[i], static_cast<float>(values[i]) / scale) << "sample " << i;
        }
        EXPECT_EQ(io::readWav(target()).sampleRate, 48000.0);
        EXPECT_EQ(bytesOf(target()).substr(34, 2), std::string("\x18\x00", 2));  // 24 bits
        EXPECT_EQ(bytesOf(source), before);
        EXPECT_EQ(import.partlyRead(), std::nullopt);
    }
}

TEST_F(SoundImportTest, StereoIsTheAverageWithinOneStepOf24Bits) {
    for (const int bits : {16, 24}) {
        SCOPED_TRACE(bits);
        const std::vector<std::int32_t> values = sweep(60'002, bits);
        SoundImport import(io::openSoundFile(write("in.wav", wav(values, bits, 2))), target());

        ASSERT_EQ(run(import), Step::Done);

        const std::vector<float> out = samplesOf(target());
        ASSERT_EQ(out.size(), values.size() / 2);
        const double scale = bits == 16 ? 32768.0 : 8388608.0;
        for (std::size_t i = 0; i < out.size(); ++i) {
            const double average = (static_cast<double>(values[2 * i]) + values[2 * i + 1]) / 2.0 / scale;
            ASSERT_NEAR(static_cast<double>(out[i]), average, 1.0 / 8388608.0) << "frame " << i;
        }
    }
}

TEST_F(SoundImportTest, TheAverageIsOfAllTheChannels) {
    Spec spec{.channels = 3, .stated = 800, .present = 800, .frame = {0.5f, -0.25f, 0.5f}};
    SoundImport import = importOf(spec);

    ASSERT_EQ(run(import), Step::Done);

    EXPECT_EQ(samplesOf(target()), std::vector<float>(800, 0.25f));
}

TEST_F(SoundImportTest, AboveTheMaximumIsCutAndNotANumberIsSilence) {
    const float nan = std::numeric_limits<float>::quiet_NaN();
    for (const auto& [value, expected] :
         {std::pair{1.5f, 8388607.0f / 8388608.0f}, std::pair{-1.5f, -1.0f}, std::pair{nan, 0.0f}}) {
        SoundImport import = importOf({.stated = 800, .present = 800, .frame = {value}});

        ASSERT_EQ(run(import), Step::Done);

        EXPECT_EQ(samplesOf(target()), std::vector<float>(800, expected));
    }
}

TEST_F(SoundImportTest, AStepIsOneSecondEvenWhenTheStreamGivesLess) {
    std::size_t largest = 0;
    SoundImport import = importOf({.channels = 2,
                                   .stated = 20'000,
                                   .present = 20'000,
                                   .frame = {0.5f, 0.5f},
                                   .largestRead = &largest,
                                   .atMost = 3000});
    EXPECT_EQ(import.progress(), 0.0);

    EXPECT_EQ(import.step(), Step::More);
    EXPECT_EQ(import.progress(), 0.4);
    EXPECT_EQ(import.step(), Step::More);
    EXPECT_EQ(import.step(), Step::Done);
    EXPECT_EQ(import.progress(), 1.0);
    EXPECT_EQ(import.step(), Step::Done);

    EXPECT_EQ(largest, 2U * kRate);
    EXPECT_EQ(samplesOf(target()).size(), 20'000U);
}

TEST_F(SoundImportTest, ThirtyMinutesNeverAskForMoreThanOneSecond) {
    std::size_t largest = 0;
    constexpr std::uint64_t kFrames = 30 * 60 * std::uint64_t{kRate};
    SoundImport import = importOf(
        {.channels = 2, .stated = kFrames, .present = kFrames, .frame = {0.5f, 0.0f}, .largestRead = &largest});

    ASSERT_EQ(run(import), Step::Done);

    EXPECT_EQ(largest, 2U * kRate);
    EXPECT_EQ(std::filesystem::file_size(target()), 44U + kFrames * 3U);
}

TEST_F(SoundImportTest, ThirtyOneMinutesPassAndOneFrameMoreIsTooLong) {
    constexpr std::uint64_t kMost = 1860 * std::uint64_t{kRate};
    for (const bool stated : {true, false}) {
        SCOPED_TRACE(stated);
        SoundImport most = importOf({.stated = stated ? kMost : 0, .present = kMost});
        EXPECT_EQ(run(most), Step::Done);

        std::filesystem::remove(target());
        SoundImport more = importOf({.stated = stated ? kMost + 1 : 0, .present = kMost + 1});
        const Step first = more.step();
        // Stated: refused before anything is decoded. Not stated: when the second past the limit arrives.
        EXPECT_EQ(first, stated ? Step::TooLong : Step::More);
        EXPECT_EQ(std::filesystem::exists(target()), !stated);
        EXPECT_EQ(run(more), Step::TooLong);
        EXPECT_EQ(more.step(), Step::TooLong);
    }
}

TEST_F(SoundImportTest, ASoundOfLessThanFiveHundredthsOfASecondIsNone) {
    SoundImport shortest = importOf({.stated = 400, .present = 400});
    EXPECT_EQ(run(shortest), Step::Done);
    SoundImport shorter = importOf({.stated = 399, .present = 399});
    EXPECT_EQ(run(shorter), Step::NotASound);
    SoundImport nothing = importOf({});
    EXPECT_EQ(run(nothing), Step::NotASound);
}

TEST_F(SoundImportTest, TakesRatesFrom8To192KHz) {
    for (const auto& [rate, expected] : {std::pair{7999U, Step::NotASound}, std::pair{8000U, Step::Done},
                                         std::pair{192'000U, Step::Done}, std::pair{192'001U, Step::NotASound}}) {
        SCOPED_TRACE(rate);
        std::filesystem::remove(target());
        SoundImport import = importOf({.sampleRate = rate, .stated = rate, .present = rate});

        EXPECT_EQ(run(import), expected);
        EXPECT_EQ(std::filesystem::exists(target()), expected == Step::Done);
    }
}

TEST_F(SoundImportTest, TakesUpTo8Channels) {
    for (const auto& [channels, expected] :
         {std::pair{8U, Step::Done}, std::pair{9U, Step::NotASound}, std::pair{254U, Step::NotASound}}) {
        SCOPED_TRACE(channels);
        std::filesystem::remove(target());
        std::size_t largest = 0;
        SoundImport import = importOf({.channels = channels,
                                       .stated = 800,
                                       .present = 800,
                                       .frame = std::vector<float>(channels, 0.25f),
                                       .largestRead = &largest});

        EXPECT_EQ(run(import), expected);
        EXPECT_EQ(std::filesystem::exists(target()), expected == Step::Done);
        EXPECT_EQ(largest, expected == Step::Done ? std::size_t{channels} * kRate : 0U);  // no block for the others
    }
}

TEST_F(SoundImportTest, WhatIsMissingDecides) {
    struct Case {
        std::uint64_t stated;
        std::uint64_t present;
        Step step;
        bool partly;
    };
    for (const Case& c : {Case{80'000, 76'000, Step::Done, false},  // 0.5 s missing
                          Case{80'000, 75'999, Step::Done, true},   // one frame more
                          Case{80'000, 72'000, Step::Done, true},   // 90%
                          Case{80'000, 71'999, Step::NotASound, false},
                          Case{8000, 4000, Step::Done, false},  // 1 s: 0.5 s is half of it
                          Case{8000, 3999, Step::NotASound, false},
                          Case{0, 3999, Step::Done, false},       // no stated length: it cannot be known
                          Case{800, 8000, Step::Done, false}}) {  // more than stated
        for (const bool damaged : {false, true}) {
            SCOPED_TRACE(std::to_string(c.present) + " of " + std::to_string(c.stated) + (damaged ? ", damaged" : ""));
            SoundImport import = importOf({.stated = c.stated, .present = c.present, .damaged = damaged});

            if (damaged && c.stated == 0) {  // damaged, but not by how much
                EXPECT_THROW(static_cast<void>(run(import)), io::SoundError);
                EXPECT_EQ(import.step(), Step::NotASound);
                continue;
            }

            EXPECT_EQ(run(import), c.step);
            const std::optional<SoundImport::PartlyRead> partly = import.partlyRead();
            ASSERT_EQ(partly.has_value(), c.partly);
            if (partly) {
                EXPECT_EQ(partly->framesRead, c.present);
                EXPECT_EQ(partly->framesStated, c.stated);
                EXPECT_EQ(partly->sampleRate, kRate);
            }
            if (c.step == Step::Done) {
                EXPECT_EQ(samplesOf(target()).size(), c.present);
            }
        }
    }
}

TEST_F(SoundImportTest, WithoutAStatedLengthThereIsNoProgress) {
    SoundImport import = importOf({.present = 20'000});

    EXPECT_EQ(import.progress(), std::nullopt);
    EXPECT_EQ(import.step(), Step::More);
    EXPECT_EQ(import.progress(), std::nullopt);
}

TEST_F(SoundImportTest, ATargetThatCannotBeWrittenThrows) {
    SoundImport import(std::make_unique<FakeStream>(Spec{.stated = 800, .present = 800}), file("missing") / "out.wav");

    EXPECT_THROW(static_cast<void>(import.step()), io::WavError);
    EXPECT_EQ(import.step(), Step::NotSaved);
}

#ifdef __linux__
TEST_F(SoundImportTest, AFullDiskThrows) {
    SoundImport import(std::make_unique<FakeStream>(Spec{.stated = 800, .present = 800}), "/dev/full");

    EXPECT_THROW(static_cast<void>(import.step()), io::WavError);
    EXPECT_EQ(import.step(), Step::NotSaved);
}
#endif

TEST_F(SoundImportTest, TheSourceIsClosedAfterTheLastStep) {
    const std::filesystem::path source = write("in.wav", wav(sweep(4800, 16), 16, 1));
    SoundImport import(io::openSoundFile(source), target());

    ASSERT_EQ(run(import), Step::Done);

    // Windows refuses to remove an open file.
    EXPECT_TRUE(std::filesystem::remove(source));
}

/// The test sounds, whole and cut as by a download that was interrupted.
TEST_F(SoundImportTest, ImportsTheTestSoundsWholeAndCut) {
    for (const char* name : {"long.wav", "long.mp3", "long.flac"}) {
        SCOPED_TRACE(name);
        const bool isWav = std::string(name) == "long.wav";
        const std::string bytes = isWav ? wav(std::vector<std::int32_t>(std::size_t{8} * 48000, 1000), 16, 1)
                                        : bytesOf(std::filesystem::path(MD_SOUNDS_DIR) / name);
        const std::uint64_t rate = isWav ? 48000 : 8000;
        for (const std::size_t percent : {100U, 93U, 70U}) {
            SCOPED_TRACE(percent);
            const std::filesystem::path source = write(name, bytes.substr(0, bytes.size() * percent / 100U));
            std::unique_ptr<io::ISoundStream> stream = io::openSoundFile(source);
            ASSERT_NE(stream, nullptr);
            SoundImport import(std::move(stream), target());

            const Step step = run(import);

            ASSERT_EQ(step, percent == 70U ? Step::NotASound : Step::Done);
            ASSERT_EQ(import.partlyRead().has_value(), percent == 93U);
            if (percent == 100U) {
                EXPECT_NEAR(static_cast<double>(samplesOf(target()).size()), 8.0 * static_cast<double>(rate),
                            0.1 * static_cast<double>(rate));
            }
            if (percent == 93U) {
                EXPECT_EQ(samplesOf(target()).size(), import.partlyRead()->framesRead);
                EXPECT_NEAR(static_cast<double>(import.partlyRead()->framesStated), 8.0 * static_cast<double>(rate),
                            0.1 * static_cast<double>(rate));
            }
        }
    }
}
