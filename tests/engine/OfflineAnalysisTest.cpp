#include "muffledduck/audio/WavFileSource.hpp"
#include "muffledduck/core/AudioBuffer.hpp"
#include "muffledduck/dsp/NoteMath.hpp"
#include "muffledduck/dsp/SignalGenerator.hpp"
#include "muffledduck/engine/OfflineAnalysis.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <filesystem>
#include <optional>
#include <regex>
#include <string>
#include <vector>

namespace muffledduck::engine {
namespace {

using profiles::InstrumentId;

TEST(OfflineAnalysis, WavFileGivesTheRightNote) {
    // Write an instrument-like tone to a WAV file and run it through the same path as `pitch file.wav`.
    const std::filesystem::path path = std::filesystem::temp_directory_path() / "md_offline_guitar_E2.wav";
    const std::vector<float> samples = dsp::generateSignal(dsp::SignalSpec::guitarLike(82.41), 44100.0, 44100);
    core::AudioBuffer buffer(2, samples.size());
    for (std::size_t ch = 0; ch < 2; ++ch) {
        std::copy(samples.begin(), samples.end(), buffer.view().channel(ch).begin());
    }
    io::writeWav(path, buffer, 44100.0);

    double sampleRate = 0.0;
    const std::vector<float> mono = audio::WavFileSource::readMono(path, sampleRate);
    std::filesystem::remove(path);
    EXPECT_EQ(sampleRate, 44100.0);

    const std::vector<TimedReading> readings = analyzeRecording(mono, sampleRate, InstrumentId::Guitar, 440.0);
    EXPECT_EQ(readings.size(), 50u);
    const std::optional<RecordingSummary> summary = summarize(readings, 440.0);
    ASSERT_TRUE(summary.has_value());
    EXPECT_EQ(dsp::noteName(summary->midi), "E2");
    EXPECT_NEAR(summary->cents, 0.0, 2.0);
    EXPECT_GT(summary->voicedFrames, 40u);
}

TEST(OfflineAnalysis, SilentRecordingHasNoSummary) {
    const std::vector<float> silence(48000, 0.0f);
    EXPECT_FALSE(summarize(analyzeRecording(silence, 48000.0, InstrumentId::Guitar, 440.0), 440.0).has_value());
}

// Golden files: real recordings in tests/golden, named <instrument>_<note>.wav, for example
// guitar_E2.wav, tenor-sax_C4.wav (concert pitch), piano_A0.wav. See tests/golden/README.md.
TEST(GoldenRecordings, EachRecordingGivesTheNoteInItsName) {
    const std::filesystem::path directory = MD_GOLDEN_DIR;
    const std::regex pattern(R"(([a-z-]+)_([A-G]#?-?\d)\.wav)");
    std::size_t checked = 0;
    if (std::filesystem::exists(directory)) {
        for (const std::filesystem::directory_entry& entry : std::filesystem::directory_iterator(directory)) {
            const std::string fileName = entry.path().filename().string();
            std::smatch match;
            if (!std::regex_match(fileName, match, pattern)) {
                continue;
            }
            const std::optional<InstrumentId> instrument = profiles::instrumentFromKey(match[1].str());
            ASSERT_TRUE(instrument.has_value()) << fileName << ": unknown instrument";
            double sampleRate = 0.0;
            const std::vector<float> mono = audio::WavFileSource::readMono(entry.path(), sampleRate);
            const std::optional<RecordingSummary> summary =
                summarize(analyzeRecording(mono, sampleRate, *instrument, 440.0), 440.0);
            ASSERT_TRUE(summary.has_value()) << fileName << ": no pitch found";
            EXPECT_EQ(dsp::noteName(summary->midi), match[2].str()) << fileName;
            ++checked;
        }
    }
    if (checked == 0) {
        GTEST_SKIP() << "no golden recordings in " << directory.string() << " yet (see README.md there)";
    }
}

}  // namespace
}  // namespace muffledduck::engine
