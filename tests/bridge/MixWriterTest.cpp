#include "muffledduck/bridge/MixWriter.hpp"
#include "muffledduck/bridge/TrackSound.hpp"

#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/io/WavFile.hpp"
#include "muffledduck/io/WavReader.hpp"
#include "muffledduck/mix/ResampledSource.hpp"
#include "muffledduck/tempo/TempoSource.hpp"
#include "muffledduck/tune/TunedSource.hpp"
#include "support/MelodySynth.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <limits>
#include <memory>
#include <new>
#include <numbers>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace {

// The largest allocation while g_watched: what is read from a file or worked out is allocated before it is used.
constinit std::atomic<bool> g_watched{false};
constinit std::atomic<std::size_t> g_largestAllocation{0};
/// The next allocation of this size throws std::bad_alloc. 0: none.
constinit std::atomic<std::size_t> g_failingSize{0};
void freeMemory(void* memory) noexcept { std::free(memory); }
// As in PeaksTest: a volatile pointer so that GCC does not take free() for a mismatch, and constinit because other
// files delete memory before this one's variables are initialized at run time (MSVC, where std::free comes from a DLL).
constinit void (*volatile g_free)(void*) noexcept = &freeMemory;

void note(std::size_t size) noexcept {
    if (g_watched.load() && size > g_largestAllocation.load()) {
        g_largestAllocation.store(size);
    }
}

}  // namespace

void* operator new(std::size_t size) {
    note(size);
    std::size_t failing = size;
    if (size != 0 && g_failingSize.compare_exchange_strong(failing, 0)) {
        throw std::bad_alloc();
    }
    void* memory = std::malloc(size == 0 ? 1 : size);
    if (memory == nullptr) {
        throw std::bad_alloc();
    }
    return memory;
}

// The other scalar form is replaced too, so that every delete below frees what malloc() gave.
void* operator new(std::size_t size, const std::nothrow_t& /*tag*/) noexcept {
    note(size);
    return std::malloc(size == 0 ? 1 : size);
}

void operator delete(void* memory) noexcept { g_free(memory); }

void operator delete(void* memory, std::size_t /*size*/) noexcept { g_free(memory); }

using namespace muffledduck;
using bridge::MixWriter;
using Step = MixWriter::Step;
using Sound = MixWriter::Sound;
using Range = MixWriter::Range;
using edit::Edit;
using edit::EditKind;

namespace {

constexpr std::uint32_t kRate = 8000;
constexpr std::int32_t kMax = 8388607;
constexpr std::int32_t kMin = -8388608;

std::string littleEndian(std::uint64_t value, int numBytes) {
    std::string result;
    for (int i = 0; i < numBytes; ++i) {
        result += static_cast<char>((value >> (8U * static_cast<unsigned>(i))) & 0xFFU);
    }
    return result;
}

/// The 44 bytes before the samples of a 24-bit PCM WAV, as the app writes them.
std::string header(std::uint32_t sampleRate, std::uint64_t numFrames, std::uint16_t channels = 1) {
    const std::uint64_t dataSize = numFrames * 3 * channels;
    return "RIFF" + littleEndian(36U + dataSize + (dataSize & 1U), 4) + "WAVEfmt " + littleEndian(16, 4) +
           littleEndian(1, 2) + littleEndian(channels, 2) + littleEndian(sampleRate, 4) +
           littleEndian(std::uint64_t{sampleRate} * 3 * channels, 4) + littleEndian(3U * channels, 2) +
           littleEndian(24, 2) + "data" + littleEndian(dataSize, 4);
}

std::string bytesOf(const std::filesystem::path& path) {
    std::ifstream in(path, std::ios::binary);
    return {std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>()};
}

/// The samples of a 24-bit file, as integers.
std::vector<std::int32_t> samplesOf(const std::filesystem::path& path) {
    io::WavData data = io::readWav(path);
    std::vector<std::int32_t> values;
    for (const float sample : data.buffer.channel(0)) {
        values.push_back(static_cast<std::int32_t>(std::lround(sample * 8388608.0f)));
    }
    return values;
}

std::vector<std::int32_t> tone(std::size_t count, double hz, double amplitude, std::uint32_t sampleRate = kRate) {
    std::vector<std::int32_t> values(count);
    for (std::size_t i = 0; i < count; ++i) {
        const double phase = 2.0 * std::numbers::pi * hz * static_cast<double>(i) / sampleRate;
        values[i] = static_cast<std::int32_t>(std::lround(amplitude * kMax * std::sin(phase)));
    }
    return values;
}

/// Of the sine of `hz` in the samples, 1 = full scale.
double amplitudeAt(const std::vector<std::int32_t>& values, double hz) {
    double sine = 0.0;
    double cosine = 0.0;
    for (std::size_t i = 0; i < values.size(); ++i) {
        const double phase = 2.0 * std::numbers::pi * hz * static_cast<double>(i) / kRate;
        sine += values[i] * std::sin(phase);
        cosine += values[i] * std::cos(phase);
    }
    return 2.0 * std::hypot(sine, cosine) / static_cast<double>(values.size()) / 8388608.0;
}

/// The part of `values` that a range of a mix is.
std::vector<std::int32_t> part(const std::vector<std::int32_t>& values, std::size_t first, std::size_t end) {
    return {values.begin() + static_cast<std::ptrdiff_t>(first), values.begin() + static_cast<std::ptrdiff_t>(end)};
}

int run(MixWriter& writer) {
    int steps = 1;
    while (writer.step() == Step::More) {
        ++steps;
    }
    return steps;
}

std::size_t failingSound(MixWriter& writer) {
    try {
        run(writer);
    } catch (const mix::SoundReadError& error) {
        return error.index();
    }
    ADD_FAILURE() << "no sound failed";
    return 999;
}

/// A map made by hand of a recording of `numFrames`: two joined notes of marks 100 frames apart, from frame 500 to
/// 1000 frames before the end.
std::shared_ptr<const tune::PitchMap> handMap(std::uint64_t numFrames, std::uint32_t sampleRate = kRate) {
    std::shared_ptr<tune::PitchMap> map = std::make_shared<tune::PitchMap>();
    map->sampleRate = sampleRate;
    map->numFrames = numFrames;
    for (std::uint64_t mark = 500; mark + 1000 <= numFrames; mark += 100) {
        map->marks.push_back(static_cast<double>(mark));
        map->pitches.push_back(static_cast<float>(69.0 + 12.0 * std::log2(sampleRate / 100.0 / 440.0)));
    }
    const std::uint32_t count = static_cast<std::uint32_t>(map->marks.size());
    map->notes = {{0, count / 2, map->pitches[0], false}, {count / 2, count, map->pitches[0], true}};
    return map;
}

const std::vector<tune::NoteMove> kMoves{{2.0f, 0.0f}, {-3.0f, 0.5f}};

/// The sound tuned, then edited, then converted to `mixRate`: made of the libraries themselves.
std::vector<float> tunedThenEdited(const std::vector<float>& samples, const Sound& sound, std::uint32_t mixRate) {
    std::unique_ptr<core::ISampleSource> source =
        std::make_unique<tune::TunedSource>(std::make_unique<test::MemorySound>(samples), *sound.pitch, sound.moves);
    source = edit::editedSound(std::move(source), sound.sampleRate, sound.edits);
    if (sound.sampleRate != mixRate) {
        source = std::make_unique<mix::ResampledSource>(std::move(source), sound.sampleRate, mixRate);
    }
    std::vector<float> out(static_cast<std::size_t>(source->numFrames()));
    source->read(0, out);
    return out;
}

/// The samples as floats, as a file gives them.
std::vector<float> floatsOf(const std::vector<std::int32_t>& values) {
    std::vector<float> samples;
    for (const std::int32_t value : values) {
        samples.push_back(static_cast<float>(value) / 8388608.0f);
    }
    return samples;
}

/// A folder of its own for each test, removed afterwards.
class MixWriterTest : public ::testing::Test {
protected:
    void SetUp() override {
        const std::string name = ::testing::UnitTest::GetInstance()->current_test_info()->name();
        m_folder = std::filesystem::temp_directory_path() / ("md_mix_writer_" + name);
        std::filesystem::remove_all(m_folder);
        std::filesystem::create_directories(m_folder);
    }
    void TearDown() override { std::filesystem::remove_all(m_folder); }

    [[nodiscard]] std::filesystem::path file(const std::string& name) const { return m_folder / name; }
    [[nodiscard]] std::filesystem::path target() const { return file("mix.wav"); }

    std::filesystem::path write(const std::string& name, const std::string& bytes) const {
        std::ofstream(file(name), std::ios::binary).write(bytes.data(), static_cast<std::streamsize>(bytes.size()));
        return file(name);
    }

    /// A mono 24-bit file of `values`, as a sound of a mix.
    [[nodiscard]] Sound sound(const std::string& name, const std::vector<std::int32_t>& values, std::uint64_t start = 0,
                              float levelDb = 0.0f, std::uint32_t sampleRate = kRate) const {
        std::string bytes = header(sampleRate, values.size());
        for (const std::int32_t value : values) {
            bytes += littleEndian(static_cast<std::uint32_t>(value), 3);
        }
        if ((values.size() * 3) % 2 != 0) {
            bytes += '\0';
        }
        return {write(name, bytes), sampleRate, values.size(), start, levelDb};
    }

    /// A mono 32-bit float file of `values`, as one put in the folder of the recordings.
    [[nodiscard]] Sound floatSound(const std::string& name, const std::vector<float>& values) const {
        const std::uint64_t dataSize = values.size() * sizeof(float);
        std::string bytes = "RIFF" + littleEndian(36U + dataSize, 4) + "WAVEfmt " + littleEndian(16, 4) +
                            littleEndian(3, 2) + littleEndian(1, 2) + littleEndian(kRate, 4) +
                            littleEndian(std::uint64_t{kRate} * sizeof(float), 4) + littleEndian(sizeof(float), 2) +
                            littleEndian(32, 2) + "data" + littleEndian(dataSize, 4);
        for (const float value : values) {
            std::uint32_t bits = 0;
            std::memcpy(&bits, &value, sizeof(bits));
            bytes += littleEndian(bits, 4);
        }
        return {write(name, bytes), kRate, values.size(), 0, 0.0f};
    }

    [[nodiscard]] MixWriter writerOf(std::vector<Sound> sounds, std::uint32_t sampleRate = kRate) const {
        return MixWriter(std::move(sounds), sampleRate, target(), false);
    }

    /// The samples of the mix of `sounds`.
    [[nodiscard]] std::vector<std::int32_t> mixed(std::vector<Sound> sounds, float* turnedDownDb = nullptr,
                                                  std::uint32_t sampleRate = kRate) const {
        MixWriter writer = writerOf(std::move(sounds), sampleRate);
        run(writer);
        if (turnedDownDb != nullptr) {
            *turnedDownDb = writer.turnedDownDb();
        }
        return samplesOf(target());
    }

    /// The samples of the mix of `sounds`, of `range` only.
    [[nodiscard]] std::vector<std::int32_t> ranged(std::vector<Sound> sounds, Range range,
                                                   std::uint32_t sampleRate = kRate) const {
        MixWriter writer(std::move(sounds), sampleRate, target(), false, range);
        run(writer);
        EXPECT_EQ(writer.turnedDownDb(), 0.0f);
        return samplesOf(target());
    }

private:
    std::filesystem::path m_folder;
};

TEST_F(MixWriterTest, RefusesNoSoundAndRatesItCannotUseAndTouchesNoFile) {
    const Sound usable{file("missing.wav"), 48000, 10, 0, 0.0f};
    const auto refused = [&](std::vector<Sound> sounds, std::uint32_t rate) {
        EXPECT_THROW(static_cast<void>(writerOf(std::move(sounds), rate)), std::invalid_argument) << rate;
    };
    refused({}, 48000);
    refused({usable}, 7999);
    refused({usable}, 192001);
    refused({usable}, 44100);  // a sound above the rate of the mix
    refused({Sound{file("missing.wav"), 7999, 10, 0, 0.0f}}, 48000);
    EXPECT_NO_THROW(static_cast<void>(writerOf({usable}, 192000)));
    EXPECT_FALSE(std::filesystem::exists(target()));
}

TEST_F(MixWriterTest, EachSoundStartsAtItsFrameWithItsGain) {
    std::vector<std::int32_t> click(100, 0);
    click[0] = 1 << 20;

    const std::vector<std::int32_t> result =
        mixed({sound("a.wav", click, 0, -6.0f), sound("b.wav", click, 12345, 6.0f), sound("c.wav", click, 20000)});

    ASSERT_EQ(result.size(), 20100U);  // the end of the last one
    const auto db = [&](std::size_t at) { return 20.0 * std::log10(result[at] / static_cast<double>(1 << 20)); };
    EXPECT_NEAR(db(0), -6.0, 0.1);
    EXPECT_NEAR(db(12345), 6.0, 0.1);
    EXPECT_EQ(result[20000], 1 << 20);
    for (std::size_t i = 0; i < result.size(); ++i) {
        if (i != 0 && i != 12345 && i != 20000) {
            ASSERT_EQ(result[i], 0) << i;
        }
    }
}

TEST_F(MixWriterTest, ALowerRateIsConvertedAndKeepsItsLength) {
    const Sound low = sound("low.wav", tone(44100, 500.0, 0.25, 44100), 4800, 0.0f, 44100);
    const Sound high = sound("high.wav", std::vector<std::int32_t>(100, 0), 0, 0.0f, 48000);

    const std::vector<std::int32_t> result = mixed({low, high}, nullptr, 48000);

    EXPECT_EQ(result.size(), 4800U + 48000U);
    const std::vector<std::int32_t> expected = tone(48000, 500.0, 0.25, 48000);
    for (std::size_t i = 100; i < 47900; ++i) {
        ASSERT_NEAR(result[4800 + i], expected[i], 1000) << i;
    }
}

TEST_F(MixWriterTest, OneSoundAtZeroDbGivesTheSameBytes) {
    std::vector<std::int32_t> noise(3 * kRate + 1);
    for (std::size_t i = 0; i < noise.size(); ++i) {
        noise[i] = static_cast<std::int32_t>((i * 2654435761U) % (1U << 24U)) + kMin;
    }
    noise[1] = kMin;
    noise[2] = kMax;
    const Sound only = sound("noise.wav", noise);

    MixWriter writer = writerOf({only});
    EXPECT_EQ(run(writer), 4);

    EXPECT_EQ(writer.turnedDownDb(), 0.0f);
    EXPECT_TRUE(bytesOf(target()) == bytesOf(only.file));
    EXPECT_EQ(writer.step(), Step::Done);  // and nothing more
    EXPECT_TRUE(bytesOf(target()) == bytesOf(only.file));
}

TEST_F(MixWriterTest, TwoFullScaleTonesAreTurnedDownWithoutFlatTops) {
    const std::vector<std::int32_t> full = tone(2 * kRate, 440.0, 1.0);
    float turnedDownDb = 0.0f;

    const std::vector<std::int32_t> result = mixed({sound("a.wav", full), sound("b.wav", full)}, &turnedDownDb);

    const std::int32_t loudest = *std::max_element(result.begin(), result.end());
    EXPECT_GT(loudest, 0.98 * 8388608);
    EXPECT_LT(loudest, kMax);
    EXPECT_NEAR(turnedDownDb, 6.108f, 0.01f);
    ASSERT_EQ(result.size(), full.size());
    for (std::size_t i = 0; i < full.size(); ++i) {
        ASSERT_NEAR(result[i], 0.99 * full[i], 2.0) << i;  // the same shape
    }
}

TEST_F(MixWriterTest, TurningDownKeepsTheBalance) {
    const std::vector<std::int32_t> result =
        mixed({sound("a.wav", tone(2 * kRate, 440.0, 1.0)), sound("b.wav", tone(2 * kRate, 1000.0, 0.5))});

    EXPECT_NEAR(20.0 * std::log10(amplitudeAt(result, 440.0) / amplitudeAt(result, 1000.0)), 6.0206, 0.01);
    const std::int32_t loudest = *std::max_element(result.begin(), result.end());
    EXPECT_GT(loudest, 0.98 * 8388608);
    EXPECT_LE(loudest, kMax);
}

TEST_F(MixWriterTest, ASumThatJustFitsIsNotTurnedDown) {
    float turnedDownDb = 1.0f;

    const std::vector<std::int32_t> result = mixed(
        {sound("a.wav", {4000000, -4000000, 100}), sound("b.wav", {kMax - 4000000, kMin + 4000000, 1})}, &turnedDownDb);

    EXPECT_EQ(turnedDownDb, 0.0f);
    EXPECT_EQ(result, (std::vector<std::int32_t>{kMax, kMin, 101}));
}

TEST_F(MixWriterTest, ASumOneStepTooLoudIsTurnedDown) {
    for (const auto& [first, second] : {std::pair{kMax, 1}, std::pair{kMin, -1}}) {
        float turnedDownDb = 0.0f;
        const std::vector<std::int32_t> result =
            mixed({sound("a.wav", {first}), sound("b.wav", {second})}, &turnedDownDb);

        EXPECT_GT(turnedDownDb, 0.0f);
        ASSERT_EQ(result.size(), 1U);
        EXPECT_NEAR(std::abs(result[0]), 0.99 * 8388608, 2.0);
    }
}

TEST_F(MixWriterTest, ASoundTooLoudOnlyAtTheEndTurnsTheWholeMixDown) {
    std::vector<std::int32_t> values(3 * kRate + 10, 1 << 20);
    values.back() = kMax;

    MixWriter writer = writerOf({sound("a.wav", values, 0, 6.0f)});
    const int steps = run(writer);

    EXPECT_EQ(steps, 8);  // 4 s written or measured, then 4 s written again
    const std::vector<std::int32_t> result = samplesOf(target());
    ASSERT_EQ(result.size(), values.size());
    EXPECT_NEAR(result.back(), 0.99 * 8388608, 2.0);
    const double expected = (1 << 20) * 0.99 * 8388608.0 / kMax;
    EXPECT_NEAR(result.front(), expected, 2.0);
    EXPECT_NEAR(result[result.size() - 2], expected, 2.0);
    EXPECT_NEAR(writer.turnedDownDb(), 6.0f + 0.087f, 0.01f);
}

TEST_F(MixWriterTest, ASampleThatIsNotANumberIsSilenceAndChangesNothingElse) {
    for (const float bad : {std::numeric_limits<float>::quiet_NaN(), std::numeric_limits<float>::infinity(),
                            -std::numeric_limits<float>::infinity()}) {
        float turnedDownDb = 1.0f;

        const std::vector<std::int32_t> result = mixed({floatSound("a.wav", {0.25f, bad, -0.5f})}, &turnedDownDb);

        EXPECT_EQ(turnedDownDb, 0.0f) << bad;
        EXPECT_EQ(result, (std::vector<std::int32_t>{1 << 21, 0, -(1 << 22)})) << bad;
    }
}

TEST_F(MixWriterTest, ASampleThatIsNotANumberIsSilenceInAMixThatIsTurnedDown) {
    for (const float bad : {std::numeric_limits<float>::quiet_NaN(), std::numeric_limits<float>::infinity(),
                            -std::numeric_limits<float>::infinity()}) {
        float turnedDownDb = 0.0f;

        const std::vector<std::int32_t> result = mixed({floatSound("a.wav", {bad, 2.0f, -0.5f})}, &turnedDownDb);

        EXPECT_NEAR(turnedDownDb, 20.0f * std::log10(2.0f / 0.99f), 0.01f) << bad;
        ASSERT_EQ(result.size(), 3U);
        EXPECT_EQ(result[0], 0) << bad;
        EXPECT_NEAR(result[1], 0.99 * 8388608, 2.0) << bad;
        EXPECT_NEAR(result[2], -0.2475 * 8388608, 2.0) << bad;
    }
}

TEST_F(MixWriterTest, ASampleThatIsNotANumberSilencesItsOwnSoundOnly) {
    for (const float bad : {std::numeric_limits<float>::quiet_NaN(), std::numeric_limits<float>::infinity()}) {
        std::vector<float> values(200, 0.0f);
        values[100] = bad;
        const Sound broken = floatSound("a.wav", values);
        for (const std::uint32_t rate : {kRate, std::uint32_t{11025}}) {  // as it is, and converted
            const Sound other = sound("b.wav", std::vector<std::int32_t>(200, 1 << 21), 0, 0.0f, rate);

            const std::vector<std::int32_t> result = mixed({broken, other}, nullptr, rate);

            ASSERT_GE(result.size(), 200U);
            EXPECT_EQ(part(result, 0, 200), std::vector<std::int32_t>(200, 1 << 21)) << bad << " at " << rate;
        }
    }
}

TEST_F(MixWriterTest, ALackOfMemoryIsNotASoundThatCannotBeRead) {
    MixWriter writer = writerOf({sound("a.wav", {1, 2, 3})});
    g_failingSize.store(sizeof(io::WavReader));

    EXPECT_THROW(static_cast<void>(writer.step()), std::bad_alloc);
    g_failingSize.store(0);
}

TEST_F(MixWriterTest, ASoundThatFailsWhileWrittenTurnedDownIsNamed) {
    const std::vector<std::int32_t> values(2 * kRate, kMax);
    const Sound first = sound("a.wav", values);
    const Sound second = sound("b.wav", values);
    MixWriter writer = writerOf({first, second});
    ASSERT_EQ(writer.step(), Step::More);  // too loud
    ASSERT_EQ(writer.step(), Step::More);  // measured: written again from here
    std::filesystem::resize_file(second.file, 44);

    EXPECT_EQ(failingSound(writer), 1U);
    EXPECT_TRUE(std::filesystem::remove(first.file));
    EXPECT_TRUE(std::filesystem::remove(target()));
}

TEST_F(MixWriterTest, ATargetThatFailsWhenWrittenTurnedDownFails) {
    const std::vector<std::int32_t> values(2 * kRate, kMax);
    const Sound first = sound("a.wav", values);
    const Sound second = sound("b.wav", values);
    MixWriter writer = writerOf({first, second});
    ASSERT_EQ(writer.step(), Step::More);  // too loud: the target is closed
    std::filesystem::remove(target());
    std::filesystem::create_directory(target());

    EXPECT_THROW(static_cast<void>(writer.step()), io::WavError);
    EXPECT_TRUE(std::filesystem::remove(first.file));
    EXPECT_TRUE(std::filesystem::remove(second.file));
}

TEST_F(MixWriterTest, AFileThatIsMissingOrChangedOrNotASoundNamesItsSound) {
    const std::vector<std::int32_t> values(100, 1);
    const Sound good = sound("good.wav", values);
    const std::vector<std::string> names = {"missing", "rate", "length", "stereo", "text"};
    for (const std::string& name : names) {
        Sound bad = sound(name + ".wav", values);
        if (name == "missing") {
            std::filesystem::remove(bad.file);
        } else if (name == "rate") {
            bad = sound(name + ".wav", values, 0, 0.0f, 9000);
            bad.sampleRate = kRate;
        } else if (name == "length") {
            bad.numFrames = 99;
        } else if (name == "stereo") {
            write(name + ".wav", header(kRate, 100, 2) + std::string(600, '\0'));
        } else {
            write(name + ".wav", "not a sound");
        }

        MixWriter writer = writerOf({good, bad}, 48000);

        EXPECT_EQ(failingSound(writer), 1U) << name;
        EXPECT_EQ(failingSound(writer), 1U) << name;  // the same answer again
        EXPECT_FALSE(std::filesystem::exists(target())) << name;
    }
    EXPECT_TRUE(std::filesystem::remove(good.file));  // closed
}

TEST_F(MixWriterTest, AFileCutShortWhileItIsReadNamesItsSound) {
    const std::vector<std::int32_t> values(3 * kRate, 1);
    const Sound first = sound("a.wav", values);
    const Sound second = sound("b.wav", values);
    MixWriter writer = writerOf({first, second});
    ASSERT_EQ(writer.step(), Step::More);
    std::filesystem::resize_file(second.file, 44 + 3 * kRate);

    EXPECT_EQ(failingSound(writer), 1U);
    EXPECT_TRUE(std::filesystem::remove(first.file));
    EXPECT_TRUE(std::filesystem::remove(target()));
}

TEST_F(MixWriterTest, AWriterGivenUpClosesItsFiles) {
    const Sound only = sound("a.wav", std::vector<std::int32_t>(3 * kRate, 1));
    {
        MixWriter writer = writerOf({only});
        ASSERT_EQ(writer.step(), Step::More);
    }
    EXPECT_TRUE(std::filesystem::remove(only.file));
    EXPECT_TRUE(std::filesystem::remove(target()));
}

TEST_F(MixWriterTest, ATargetInAMissingFolderIsNotASoundThatCannotBeRead) {
    const Sound only = sound("a.wav", {1, 2, 3});
    MixWriter writer({only}, kRate, file("missing") / "mix.wav", false);

    EXPECT_THROW(static_cast<void>(writer.step()), io::WavError);
    EXPECT_THROW(static_cast<void>(writer.step()), io::WavError);
    EXPECT_TRUE(std::filesystem::remove(only.file));
}

TEST_F(MixWriterTest, AFullDiskFails) {
    if (!std::filesystem::exists("/dev/full")) {
        GTEST_SKIP() << "Linux only";
    }
    MixWriter writer({sound("a.wav", {1, 2, 3})}, kRate, "/dev/full", false);

    EXPECT_THROW(static_cast<void>(writer.step()), io::WavError);
}

/// /dev/null takes the writes and refuses the sync: it shows whether the writer syncs.
TEST_F(MixWriterTest, OnlyADurableMixIsSynced) {
#ifndef __linux__
    GTEST_SKIP() << "Linux only";
#else
    const Sound only = sound("a.wav", {1, 2, 3});
    MixWriter plain({only}, kRate, "/dev/null", false);
    EXPECT_EQ(plain.step(), Step::Done);

    MixWriter durable({only}, kRate, "/dev/null", true);
    EXPECT_THROW(static_cast<void>(durable.step()), io::WavError);
#endif
}

TEST_F(MixWriterTest, ReadsAndWritesOneSecondAtATimeHoweverLongTheSoundsAre) {
    // 30 minutes of silence, as holes in the files where the system has them.
    constexpr std::uint64_t kFrames = 30 * 60 * kRate;
    std::vector<Sound> sounds;
    for (const char* name : {"a.wav", "b.wav", "c.wav", "d.wav"}) {
        const std::filesystem::path path = write(name, header(kRate, kFrames));
        std::filesystem::resize_file(path, 44 + 3 * kFrames);
        sounds.push_back({path, kRate, kFrames, 0, 0.0f});
    }
    MixWriter writer = writerOf(std::move(sounds), 2 * kRate);  // converted too

    g_largestAllocation.store(0);
    g_watched.store(true);
    for (int i = 0; i < 3; ++i) {
        ASSERT_EQ(writer.step(), Step::More);
    }
    g_watched.store(false);

    // 1 s of the mix in floats, and a little for the conversion table and the streams.
    EXPECT_LE(g_largestAllocation.load(), 2U * kRate * sizeof(float) + 1024);
    EXPECT_GE(g_largestAllocation.load(), 2U * kRate * sizeof(float));
}

TEST_F(MixWriterTest, AnEditedSoundAtZeroDbIsTheEditedSound) {
    Sound only = sound("a.wav", tone(3 * kRate + 5, 440.0, 0.5));
    only.edits = {{EditKind::Trim, {100, 3 * kRate}},
                  {EditKind::Cut, {kRate, kRate + 3000}},
                  {EditKind::FadeIn, {0, 4000}},
                  {EditKind::FadeOut, {9000, 15000}}};
    {
        const std::unique_ptr<core::ISampleSource> expected =
            edit::editedSound(std::make_unique<io::WavReader>(only.file), kRate, only.edits);
        std::vector<float> samples(static_cast<std::size_t>(expected->numFrames()));
        expected->read(0, samples);
        io::WavAppender out(file("expected.wav"), kRate, io::WavAppender::Sync::OnRequest);
        out.append(samples);
    }

    const std::vector<std::int32_t> result = mixed({only});

    EXPECT_EQ(result.size(), 3U * kRate - 100U - 3000U);
    EXPECT_TRUE(result == samplesOf(file("expected.wav")));
}

TEST_F(MixWriterTest, ARepeatedSoundAtZeroDbHasItsCopiesAndExactSilence) {
    const std::vector<std::int32_t> values = tone(2 * kRate, 440.0, 0.5);
    Sound only = sound("a.wav", values);
    only.edits = {{EditKind::Repeat, {kRate / 2, kRate}, 2, kRate}};
    const std::size_t h = kRate / 200;

    const std::vector<std::int32_t> result = mixed({only});

    ASSERT_EQ(result.size(), 4U * kRate);
    for (std::size_t copy = 1; copy <= 2; ++copy) {
        const std::size_t start = kRate / 2 + copy * kRate;
        EXPECT_TRUE(part(result, start + h, start + kRate / 2 - h) == part(values, kRate / 2 + h, kRate - h)) << copy;
        EXPECT_TRUE(part(result, start - kRate / 2 + h, start - h) == std::vector<std::int32_t>(kRate / 2 - 2 * h, 0));
    }
    // A range that begins and ends at a joint is that part of the whole.
    EXPECT_TRUE(ranged({only}, {kRate + 7, 3 * kRate - 3}) == part(result, kRate + 7, 3 * kRate - 3));
}

TEST_F(MixWriterTest, ARangeIsThatPartOfTheWholeMix) {
    constexpr std::uint32_t kMixRate = 2 * kRate;
    // Converted, with a fade over its first second; then silence; then a second sound from 5 s on.
    Sound low = sound("low.wav", tone(3 * kRate, 500.0, 0.25));
    low.edits = {{EditKind::FadeIn, {0, kRate}}, {EditKind::Cut, {2 * kRate, 2 * kRate + 4000}}};
    const Sound high = sound("high.wav", tone(2 * kMixRate, 700.0, 0.25, kMixRate), 5 * kMixRate, 0.0f, kMixRate);
    const std::vector<std::int32_t> whole = mixed({low, high}, nullptr, kMixRate);
    ASSERT_EQ(whole.size(), 7U * kMixRate);

    const std::vector<std::pair<std::size_t, std::size_t>> ranges = {
        {0, whole.size()},
        {kMixRate / 2 + 1, 3 * kMixRate},      // from the middle of the fade
        {2 * kMixRate + 3, 6 * kMixRate},      // from the converted sound
        {4 * kMixRate + 7, 5 * kMixRate + 9},  // from the silence
        {100, 101},
        {6 * kMixRate - 1, whole.size()},
    };
    for (const auto& [first, end] : ranges) {
        EXPECT_TRUE(ranged({low, high}, {first, end}, kMixRate) == part(whole, first, end)) << first << " to " << end;
    }
}

TEST_F(MixWriterTest, AnEndPastTheLastSoundIsTheEndOfTheLastSound) {
    const Sound only = sound("a.wav", tone(2 * kRate, 440.0, 0.25));
    const std::vector<std::int32_t> whole = mixed({only});

    EXPECT_TRUE(ranged({only}, {kRate, 10 * kRate}) == part(whole, kRate, 2 * kRate));
}

TEST_F(MixWriterTest, AnEmptyRangeIsRefusedOnceTheFilesAreOpen) {
    const Sound only = sound("a.wav", std::vector<std::int32_t>(100, 1));

    for (const Range range : {Range{50, 50}, Range{60, 50}, Range{100, 200}, Range{100}, Range{0, 0}}) {
        MixWriter writer({only}, kRate, target(), false, range);

        EXPECT_THROW(static_cast<void>(writer.step()), std::invalid_argument) << range.first << " to " << range.end;
        EXPECT_THROW(static_cast<void>(writer.step()), std::invalid_argument);  // the same answer again
        EXPECT_FALSE(std::filesystem::exists(target()));
    }
    EXPECT_TRUE(std::filesystem::remove(only.file));
}

TEST_F(MixWriterTest, ARangeBeforeTheFirstSoundIsSilence) {
    const Sound only = sound("a.wav", std::vector<std::int32_t>(kRate, 1000), 2 * kRate);

    EXPECT_EQ(ranged({only}, {0, kRate + 5}), std::vector<std::int32_t>(kRate + 5, 0));
}

TEST_F(MixWriterTest, ATruncatedFileIsReadAndMixedWithEditsAsFarAsItGoes) {
    const std::vector<std::int32_t> values = tone(3 * kRate, 440.0, 0.5);
    Sound only = sound("a.wav", values);
    std::filesystem::resize_file(only.file, 44 + 2 * kRate * 3 + 1);  // in the middle of a frame
    only.edits = {{EditKind::Cut, {0, kRate / 2}}, {EditKind::FadeOut, {0, kRate}}};

    const bridge::TrackShape shape = bridge::readTrack(only.file, only.edits);
    only.numFrames = shape.recordedFrames;

    EXPECT_EQ(shape.recordedFrames, 2U * kRate);
    EXPECT_EQ(shape.numFrames, 3U * kRate / 2);
    const std::vector<std::int32_t> result = mixed({only});
    ASSERT_EQ(result.size(), 3U * kRate / 2);
    // The fade ends at 1 s; what follows is the file from 1.5 s on.
    EXPECT_EQ(part(result, kRate, result.size()), part(values, 3 * kRate / 2, 2 * kRate));
}

TEST_F(MixWriterTest, ARefusedEditNamesItsSound) {
    const std::vector<std::int32_t> values(kRate, 1);
    const Sound good = sound("good.wav", values);
    Sound bad = sound("bad.wav", values);
    bad.edits = {{EditKind::Cut, {0, 4000}}, {EditKind::Trim, {0, 4001}}};  // the second one: outside what is left

    MixWriter writer = writerOf({good, bad});

    EXPECT_EQ(failingSound(writer), 1U);
    EXPECT_EQ(failingSound(writer), 1U);
    EXPECT_FALSE(std::filesystem::exists(target()));
    EXPECT_TRUE(std::filesystem::remove(good.file));
    EXPECT_TRUE(std::filesystem::remove(bad.file));
}

TEST_F(MixWriterTest, TooLoudOnlyOutsideTheRangeIsNotTurnedDown) {
    std::vector<std::int32_t> values(4 * kRate, 1 << 20);
    values.front() = kMax;
    values.back() = kMax;
    const Sound only = sound("a.wav", values, 0, 6.0f);

    const std::vector<std::int32_t> result = ranged({only}, {kRate, 3 * kRate});  // expects 0 dB

    ASSERT_EQ(result.size(), 2U * kRate);
    EXPECT_NEAR(result.front(), (1 << 20) * std::pow(10.0, 0.3), 2.0);
}

TEST_F(MixWriterTest, ATooLoudRangeIsMeasuredAndWrittenOverTheRangeOnly) {
    std::vector<std::int32_t> values(6 * kRate, 1 << 20);
    values[3 * kRate - 1] = kMax;
    MixWriter writer({sound("a.wav", values, 0, 6.0f)}, kRate, target(), false, {kRate, 3 * kRate});

    EXPECT_EQ(run(writer), 4);  // 2 s written or measured, then 2 s written again

    const std::vector<std::int32_t> result = samplesOf(target());
    ASSERT_EQ(result.size(), 2U * kRate);
    EXPECT_NEAR(result.back(), 0.99 * 8388608, 2.0);
    EXPECT_NEAR(result.front(), (1 << 20) * 0.99 * 8388608.0 / kMax, 2.0);
}

}  // namespace

namespace {

/// A trim, a cut in the middle of a note, and two fades.
std::vector<Edit> allEdits() {
    return {{EditKind::Trim, {800, 9500}},
            {EditKind::Cut, {2000, 3500}},
            {EditKind::FadeIn, {0, 1000}},
            {EditKind::FadeOut, {6000, 7000}}};
}

/// The bytes of the 24-bit file of `samples`, as the writer writes it.
std::string fileOf(const std::vector<float>& samples, std::uint32_t sampleRate, const std::filesystem::path& at) {
    {
        io::WavAppender out(at, sampleRate, io::WavAppender::Sync::OnRequest);
        out.append(samples);
    }
    return bytesOf(at);
}

TEST_F(MixWriterTest, ATunedSoundIsTunedBeforeItsEdits) {
    const std::vector<std::int32_t> values = tone(10000, 80.0, 0.5);
    Sound tuned = sound("a.wav", values);
    tuned.pitch = handMap(values.size());
    tuned.moves = kMoves;
    tuned.edits = allEdits();

    const std::vector<std::int32_t> result = mixed({tuned});

    const std::vector<float> wanted = tunedThenEdited(floatsOf(values), tuned, kRate);
    EXPECT_TRUE(bytesOf(target()) == fileOf(wanted, kRate, file("wanted.wav")));
    Sound untuned = tuned;
    untuned.pitch = nullptr;  // the moves are then of no use
    EXPECT_NE(mixed({untuned}), result);
}

TEST_F(MixWriterTest, ACorrectedNoteIsHeardInEveryCopy) {
    const std::vector<std::int32_t> values = tone(10000, 80.0, 0.5);
    Sound tuned = sound("a.wav", values);
    tuned.pitch = handMap(values.size());
    tuned.moves = kMoves;
    tuned.edits = {{EditKind::Repeat, {2000, 6000}, 2, 4000}};

    const std::vector<std::int32_t> result = mixed({tuned});

    ASSERT_EQ(result.size(), 18000U);
    const std::size_t h = kRate / 200;
    for (std::size_t copy = 1; copy <= 2; ++copy) {
        EXPECT_TRUE(part(result, 2000 + copy * 4000 + h, 6000 + copy * 4000 - h) == part(result, 2000 + h, 6000 - h));
    }
    const std::vector<float> expected = tunedThenEdited(floatsOf(values), tuned, kRate);
    ASSERT_EQ(result.size(), expected.size());
    for (std::size_t i = 0; i < result.size(); ++i) {
        ASSERT_NEAR(result[i], static_cast<double>(expected[i]) * 8388608.0, 1.0) << i;
    }
}

TEST_F(MixWriterTest, ATunedSoundOfALowerRateIsTunedBeforeItIsConverted) {
    const std::vector<std::int32_t> values = tone(10000, 80.0, 0.5);
    Sound tuned = sound("a.wav", values);
    tuned.pitch = handMap(values.size());
    tuned.moves = kMoves;
    tuned.edits = allEdits();

    static_cast<void>(mixed({tuned}, nullptr, 16000));

    const std::vector<float> wanted = tunedThenEdited(floatsOf(values), tuned, 16000);
    EXPECT_TRUE(bytesOf(target()) == fileOf(wanted, 16000, file("wanted.wav")));
}

TEST_F(MixWriterTest, ARangeOfATunedSoundIsThatPartOfTheWhole) {
    const std::vector<std::int32_t> values = tone(20000, 80.0, 0.5);
    Sound tuned = sound("a.wav", values, 300);
    tuned.pitch = handMap(values.size());
    tuned.moves = kMoves;
    tuned.edits = allEdits();
    const std::vector<std::int32_t> whole = mixed({tuned});

    for (const auto& [first, end] : {std::pair{0U, 100U}, std::pair{1777U, 1778U}, std::pair{2001U, 7303U}}) {
        EXPECT_EQ(ranged({tuned}, {first, end}), part(whole, first, end)) << first;
    }
}

/// A NaN read by the interpolation would spread to the frames around it.
TEST_F(MixWriterTest, ASampleThatIsNotANumberIsSilenceBeforeTheSoundIsTuned) {
    std::vector<float> values = floatsOf(tone(10000, 80.0, 0.5));
    values[2345] = std::numeric_limits<float>::quiet_NaN();
    Sound tuned = floatSound("a.wav", values);
    tuned.pitch = handMap(values.size());
    tuned.moves = kMoves;
    values[2345] = 0.0f;

    static_cast<void>(mixed({tuned}));

    EXPECT_TRUE(bytesOf(target()) == fileOf(tunedThenEdited(values, tuned, kRate), kRate, file("wanted.wav")));
}

TEST_F(MixWriterTest, MovesOrAMapThatDoNotFitNameTheirSound) {
    const std::vector<std::int32_t> values = tone(10000, 80.0, 0.5);
    const Sound good = sound("a.wav", values);
    for (const int fault : {0, 1, 2}) {
        SCOPED_TRACE(fault);
        Sound bad = sound("b.wav", values);
        bad.pitch = handMap(fault == 2 ? values.size() + 1 : values.size());
        bad.moves = kMoves;
        if (fault == 0) {
            bad.moves.pop_back();
        } else if (fault == 1) {
            bad.moves.push_back({});
        }
        MixWriter writer = writerOf({good, bad});

        EXPECT_EQ(failingSound(writer), 1U);
        EXPECT_FALSE(std::filesystem::exists(target()));
    }
}

}  // namespace

namespace {

constexpr std::uint32_t kSlower = 9000;

/// Three tones that do not repeat soon and a click every 0.7 s: every splice has places to choose from.
std::vector<std::int32_t> music(std::size_t count, std::uint32_t sampleRate = kRate) {
    std::vector<std::int32_t> values(count);
    for (std::size_t i = 0; i < count; ++i) {
        const double t = 2.0 * std::numbers::pi * static_cast<double>(i) / sampleRate;
        double value = 0.2 * std::sin(220.0 * t) + 0.1 * std::sin(331.0 * t) + 0.05 * std::sin(87.3 * t);
        if (i % (sampleRate * 7 / 10) < sampleRate / 500) {
            value += 0.3;
        }
        values[i] = static_cast<std::int32_t>(std::lround(value * kMax));
    }
    return values;
}

/// The plan of the whole sound, as the library makes it.
tempo::SplicePlan planOf(const std::vector<float>& samples, std::uint32_t tempo, std::uint32_t sampleRate = kRate) {
    tempo::TempoSource source(std::make_unique<test::MemorySound>(samples), sampleRate, tempo);
    while (!source.plan(source.numFrames())) {
    }
    return source.splices();
}

void expectSamePlan(const tempo::SplicePlan& plan, const tempo::SplicePlan& wanted) {
    EXPECT_EQ(plan.until, wanted.until);
    ASSERT_EQ(plan.splices.size(), wanted.splices.size());
    for (std::size_t i = 0; i < plan.splices.size(); ++i) {
        EXPECT_EQ(plan.splices[i].at, wanted.splices[i].at) << i;
        EXPECT_EQ(plan.splices[i].shift, wanted.splices[i].shift) << i;
        EXPECT_EQ(plan.splices[i].match, wanted.splices[i].match) << i;
    }
}

/// Tuned, edited, at its tempo, then converted to `mixRate`: made of the libraries themselves.
std::vector<float> stretched(const std::vector<float>& samples, const Sound& sound, std::uint32_t mixRate) {
    std::unique_ptr<core::ISampleSource> source = std::make_unique<test::MemorySound>(samples);
    if (sound.pitch) {
        source = std::make_unique<tune::TunedSource>(std::move(source), *sound.pitch, sound.moves);
    }
    source = edit::editedSound(std::move(source), sound.sampleRate, sound.edits);
    source = std::make_unique<tempo::TempoSource>(std::move(source), sound.sampleRate, sound.tempo);
    if (sound.sampleRate != mixRate) {
        source = std::make_unique<mix::ResampledSource>(std::move(source), sound.sampleRate, mixRate);
    }
    std::vector<float> out(static_cast<std::size_t>(source->numFrames()));
    source->read(0, out);
    return out;
}

TEST_F(MixWriterTest, AStretchedSoundIsItsTunedAndEditedSoundAtItsTempo) {
    const std::vector<std::int32_t> values = music(3 * kRate);
    for (const std::uint32_t tempo : {7000U, 9700U, 15000U}) {
        for (const std::uint32_t mixRate : {kRate, 2 * kRate}) {
            SCOPED_TRACE(std::to_string(tempo) + " at " + std::to_string(mixRate));
            Sound only = sound("a.wav", values);
            only.pitch = handMap(values.size());
            only.moves = kMoves;
            only.edits = {{EditKind::Cut, {4000, 6000}}, {EditKind::Repeat, {2000, 6000}, 1, 5000}};
            only.tempo = tempo;

            static_cast<void>(mixed({only}, nullptr, mixRate));

            const std::vector<float> wanted = stretched(floatsOf(values), only, mixRate);
            EXPECT_TRUE(bytesOf(target()) == fileOf(wanted, mixRate, file("wanted.wav")));
        }
    }
}

TEST_F(MixWriterTest, AtTheSameTempoTheSamplesAreThoseOfTheSoundWhateverPlanComesWithIt) {
    const Sound only = sound("a.wav", music(3 * kRate + 1));
    Sound same = only;
    same.tempo = tempo::kSameTempo;
    same.splices = {{{100, 5000, 0.5f}}, 200};

    static_cast<void>(mixed({same}));

    EXPECT_TRUE(bytesOf(target()) == bytesOf(only.file));
}

TEST_F(MixWriterTest, ASoundWithNodesFollowsThemWhateverItsTempo) {
    const std::vector<std::int32_t> values = music(3 * kRate);
    Sound only = sound("a.wav", values);
    // Also two nodes of a sound at 100%: the tempo alone would give the file as it is.
    for (const std::vector<tempo::Node>& nodes :
         {std::vector<tempo::Node>{{0, 0}, {kRate, kRate + 900}, {3 * kRate, 3 * kRate}},
          std::vector<tempo::Node>{{0, 0}, {3 * kRate, 2 * kRate}}}) {
        only.nodes = nodes;

        static_cast<void>(mixed({only}));

        tempo::TempoSource source(std::make_unique<test::MemorySound>(floatsOf(values)), kRate, nodes);
        std::vector<float> wanted(static_cast<std::size_t>(source.numFrames()));
        source.read(0, wanted);
        EXPECT_TRUE(bytesOf(target()) == fileOf(wanted, kRate, file("wanted.wav"))) << nodes.size();
    }

    std::filesystem::remove(target());
    only.nodes = {{0, 0}, {3 * kRate - 1, 3 * kRate}};  // not those of this sound
    MixWriter writer = writerOf({only});
    EXPECT_THROW(static_cast<void>(writer.step()), std::invalid_argument);
    EXPECT_FALSE(std::filesystem::exists(target()));
}

TEST_F(MixWriterTest, ARangeOfStretchedSoundsIsThatPartOfTheWhole) {
    Sound first = sound("a.wav", music(12 * kRate), 0, -6.0f);
    first.tempo = kSlower;
    Sound second = sound("b.wav", music(3 * kRate), 9 * kRate, -6.0f);
    second.tempo = 12000;
    const std::vector<std::int32_t> whole = mixed({first, second});
    ASSERT_EQ(whole.size(), (12 * kRate * 10000 + 4500) / kSlower);

    for (const auto& [from, to] : {std::pair{0U, 100U}, std::pair{6 * kRate + 3, 11 * kRate},
                                   std::pair{12 * kRate + 1, 13 * kRate}}) {
        EXPECT_TRUE(ranged({first, second}, {from, to}) == part(whole, from, to)) << from;
    }
}

TEST_F(MixWriterTest, APlanMadeBeforeWholeOrInPartChangesNoSample) {
    const std::vector<std::int32_t> values = music(12 * kRate);
    Sound only = sound("a.wav", values);
    only.tempo = kSlower;
    static_cast<void>(mixed({only}));
    const std::string wanted = bytesOf(target());
    const tempo::SplicePlan whole = planOf(floatsOf(values), kSlower);
    ASSERT_GT(whole.splices.size(), 10U);
    tempo::SplicePlan half = whole;
    half.splices.resize(whole.splices.size() / 2);
    half.until = half.splices.back().at + 1;

    for (const tempo::SplicePlan& known : {whole, half}) {
        only.splices = known;
        MixWriter writer = writerOf({only});
        run(writer);

        EXPECT_TRUE(bytesOf(target()) == wanted);
        expectSamePlan(writer.splices(0), whole);
    }
}

TEST_F(MixWriterTest, EachStepPlansOnePieceOfOneSoundAndTheFarthestItWorks) {
    Sound first = sound("a.wav", music(12 * kRate));
    first.tempo = kSlower;
    Sound second = first;
    second.tempo = 11000;
    Sound plain = sound("b.wav", music(100));
    MixWriter writer = writerOf({plain, first, second});
    EXPECT_EQ(writer.permille(), 0);
    EXPECT_EQ(writer.splices(1).until, 0U);
    EXPECT_TRUE(writer.splices(0).splices.empty());
    // 5 s of sound, at most one splice past them.
    const auto piece = [](std::uint32_t tempo) { return std::uint64_t{5} * kRate * 10000 / tempo + kRate / 5; };
    std::uint64_t firstUntil = 0;
    std::uint64_t secondUntil = 0;
    int previous = 0;
    int steps = 0;
    Step step = Step::More;
    while (step == Step::More) {
        step = writer.step();
        ++steps;
        const std::uint64_t first1 = writer.splices(1).until;
        const std::uint64_t second1 = writer.splices(2).until;
        EXPECT_TRUE(first1 == firstUntil || second1 == secondUntil) << "two sounds in step " << steps;
        EXPECT_LE(first1 - firstUntil, piece(first.tempo)) << steps;
        EXPECT_LE(second1 - secondUntil, piece(second.tempo)) << steps;
        firstUntil = first1;
        secondUntil = second1;
        EXPECT_GE(writer.permille(), previous) << steps;
        EXPECT_EQ(writer.permille() == 1000, step == Step::Done) << steps;
        previous = writer.permille();
        ASSERT_LT(steps, 1000);
    }
    EXPECT_GT(steps, 14);  // 14 s are written, and plans are made on the way
    expectSamePlan(writer.splices(1), planOf(floatsOf(music(12 * kRate)), kSlower));
    expectSamePlan(writer.splices(2), planOf(floatsOf(music(12 * kRate)), 11000));
}

TEST_F(MixWriterTest, HowFarItIsCountsThePlanNineTimes) {
    Sound only = sound("a.wav", music(40 * kRate));
    only.tempo = kSlower;  // 44.4 s heard, of which the last 14.4 are written
    Sound over = sound("b.wav", music(20 * kRate));
    over.tempo = kSlower;  // ends before the range: it counts for nothing
    MixWriter writer({over, only}, kRate, target(), false, {30 * kRate});

    // The first piece: 5 s of 40 planned, nothing written.
    ASSERT_EQ(writer.step(), Step::More);

    EXPECT_GT(writer.permille(), 100);
    EXPECT_LT(writer.permille(), 140);
    EXPECT_EQ(std::filesystem::file_size(target()), 44U);
}

TEST_F(MixWriterTest, HowFarItIsNeverGoesBackWhenTheMixIsTurnedDown) {
    Sound only = sound("a.wav", music(8 * kRate), 0, 12.0f);
    only.tempo = kSlower;
    MixWriter writer = writerOf({only});
    int previous = 0;
    Step step = Step::More;
    while (step == Step::More) {
        step = writer.step();
        EXPECT_GE(writer.permille(), previous);
        previous = writer.permille();
    }
    EXPECT_GT(writer.turnedDownDb(), 0.0f);
    EXPECT_EQ(previous, 1000);
}

/// The second writing of a mix that is turned down is counted: it does not stand at its end meanwhile.
TEST_F(MixWriterTest, NoMoreThanAQuarterOfTheStepsStandNearTheEnd) {
    for (const std::size_t count : {std::size_t{1}, std::size_t{8}}) {
        for (const float levelDb : {-30.0f, 12.0f}) {
            for (const bool planned : {false, true}) {
                SCOPED_TRACE(std::to_string(count) + " at " + std::to_string(levelDb) + (planned ? ", planned" : ""));
                Sound only = sound("a.wav", music(12 * kRate), 0, levelDb);
                only.tempo = 9700;
                if (planned) {
                    only.splices = planOf(floatsOf(music(12 * kRate)), 9700);
                }
                MixWriter writer = writerOf(std::vector<Sound>(count, only));
                std::vector<int> seen;
                Step step = Step::More;
                while (step == Step::More) {
                    step = writer.step();
                    seen.push_back(writer.permille());
                }
                EXPECT_EQ(writer.turnedDownDb() > 0.0f, levelDb > 0.0f);
                EXPECT_TRUE(std::is_sorted(seen.begin(), seen.end()));
                EXPECT_EQ(seen.back(), 1000);
                const auto near = std::count_if(seen.begin(), seen.end(), [](int value) { return value >= 990; });
                EXPECT_LE(static_cast<std::size_t>(near), seen.size() / 4) << seen.size();
            }
        }
    }
}

TEST_F(MixWriterTest, ASoundThatIsNotHeardInTheRangeIsNotPlanned) {
    Sound before = sound("a.wav", music(2 * kRate));
    before.tempo = kSlower;
    Sound heard = before;
    heard.start = 20 * kRate;
    Sound after = before;
    after.start = 40 * kRate;
    MixWriter writer({before, heard, after}, kRate, target(), false, {20 * kRate, 21 * kRate});

    run(writer);

    EXPECT_EQ(writer.splices(0).until, 0U);
    EXPECT_GT(writer.splices(1).until, 0U);
    EXPECT_EQ(writer.splices(2).until, 0U);
}

TEST_F(MixWriterTest, AFileThatFailsWhileItIsPlannedNamesItsSoundAndKeepsWhatWasPlanned) {
    const Sound first = sound("a.wav", music(100));
    Sound second = sound("b.wav", music(30 * kRate), 100 * kRate);
    second.tempo = kSlower;
    MixWriter writer = writerOf({first, second});
    // Plans its first pieces while the mix is still far from the sound.
    while (writer.splices(1).until == 0) {
        ASSERT_EQ(writer.step(), Step::More);
    }
    const std::uint64_t planned = writer.splices(1).until;
    std::filesystem::resize_file(second.file, 44 + 3 * kRate);

    EXPECT_EQ(failingSound(writer), 1U);
    EXPECT_EQ(writer.splices(1).until, planned);
    EXPECT_TRUE(std::filesystem::remove(first.file));
    EXPECT_TRUE(std::filesystem::remove(target()));
}

TEST_F(MixWriterTest, APlanThatIsWrongIsRefusedAndNeverPlayed) {
    const std::vector<std::int32_t> values = music(3 * kRate);
    Sound good = sound("a.wav", values);
    good.tempo = kSlower;
    const tempo::SplicePlan right = planOf(floatsOf(values), kSlower);
    ASSERT_GE(right.splices.size(), 2U);
    std::vector<tempo::SplicePlan> wrong(6, right);
    std::swap(wrong[0].splices[0], wrong[0].splices[1]);
    wrong[1].until = 100 * kRate;
    wrong[2].splices[0].shift += 1000;
    wrong[3].splices[0].match = 1.5f;
    wrong[4] = planOf(floatsOf(music(20 * kRate)), kSlower);  // of a longer sound
    wrong[5] = planOf(floatsOf(values), 7000);                // of another tempo

    for (std::size_t i = 0; i < wrong.size(); ++i) {
        SCOPED_TRACE(i);
        Sound bad = good;
        bad.splices = wrong[i];
        MixWriter writer = writerOf({good, bad});

        // Not SoundReadError: the sound is not gone.
        EXPECT_THROW(static_cast<void>(writer.step()), std::invalid_argument);
        EXPECT_THROW(static_cast<void>(writer.step()), std::invalid_argument);
        EXPECT_TRUE(writer.splices(1).splices.empty());
        EXPECT_EQ(writer.splices(1).until, 0U);
        EXPECT_FALSE(std::filesystem::exists(target()));
    }
    EXPECT_TRUE(std::filesystem::remove(good.file));
}

TEST_F(MixWriterTest, ATempoOutsideTheLimitsIsRefusedAtOnce) {
    for (const std::uint32_t tempo : {0U, 6999U, 15001U, 4000000000U}) {
        Sound bad{file("missing.wav"), kRate, 100};
        bad.tempo = tempo;
        EXPECT_THROW(static_cast<void>(writerOf({bad})), std::invalid_argument) << tempo;
    }
}

TEST_F(MixWriterTest, AWriterGivenUpWhilePlanningClosesItsFiles) {
    Sound only = sound("a.wav", music(30 * kRate));
    only.tempo = kSlower;
    {
        MixWriter writer = writerOf({only});
        ASSERT_EQ(writer.step(), Step::More);
    }
#ifdef __linux__
    for (const auto& entry : std::filesystem::directory_iterator("/proc/self/fd")) {
        std::error_code error;
        EXPECT_NE(std::filesystem::read_symlink(entry.path(), error), only.file);
    }
#endif
    EXPECT_TRUE(std::filesystem::remove(only.file));
}

}  // namespace
