#include "muffledduck/bridge/TunerHost.hpp"

#include "muffledduck/io/WavFile.hpp"

#include <gtest/gtest.h>

#include <array>
#include <chrono>
#include <cmath>
#include <cstddef>
#include <filesystem>
#include <memory>
#include <mutex>
#include <random>
#include <string>
#include <thread>
#include <utility>
#include <vector>

using namespace muffledduck;
using bridge::ILog;
using bridge::LogLevel;
using bridge::TunerHost;

namespace {

class FakeLog final : public ILog {
public:
    void write(LogLevel level, const std::string& line) noexcept override {
        std::lock_guard lock(m_mutex);
        m_lines.emplace_back(level, line);
    }
    [[nodiscard]] std::vector<std::pair<LogLevel, std::string>> lines() const {
        std::lock_guard lock(m_mutex);
        return m_lines;
    }
    [[nodiscard]] std::string all() const {
        std::string text;
        for (const std::pair<LogLevel, std::string>& line : lines()) {
            text += line.second + "\n";
        }
        return text;
    }

private:
    mutable std::mutex m_mutex;
    std::vector<std::pair<LogLevel, std::string>> m_lines;
};

/// Delivers only what the test pushes. The state outlives the source, which the host owns and destroys.
struct Microphone {
    audio::IAudioSink* sink = nullptr;
    bool works = true;
};

class FakeSource final : public audio::IAudioSource {
public:
    explicit FakeSource(Microphone& microphone) : m_microphone(microphone) {}

    bool start(audio::IAudioSink& sink) override {
        if (!m_microphone.works) {
            return false;
        }
        m_microphone.sink = &sink;
        sink.prepare(48000.0);
        return true;
    }
    void stop() override { m_microphone.sink = nullptr; }
    [[nodiscard]] bool isRunning() const noexcept override { return m_microphone.sink != nullptr; }
    [[nodiscard]] double sampleRate() const noexcept override { return 48000.0; }
    [[nodiscard]] std::string_view name() const noexcept override { return "Fake microphone"; }
    [[nodiscard]] std::string lastError() const override { return "no microphone here"; }

private:
    Microphone& m_microphone;
};

class TunerHostTest : public ::testing::Test {
protected:
    Microphone m_microphone;
    FakeLog m_log;
    TunerHost m_host{[this] { return std::make_unique<FakeSource>(m_microphone); }, m_log};
};

/// A name with accents and an emoji (escaped: MSVC would otherwise misread the source file).
std::filesystem::path namedFile() {
    // Each call has its own file: ctest runs several tests side by side.
    static std::random_device random;
    std::filesystem::path name(u8"md_bridge_r\u00e9p\u00e9tition_\U0001F3B7_");
    name += std::to_string(random()) + ".wav";
    return std::filesystem::temp_directory_path() / name;
}

}  // namespace

TEST_F(TunerHostTest, StartsAndStopsTheMicrophoneItIsGiven) {
    EXPECT_FALSE(m_host.isRunning());
    ASSERT_TRUE(m_host.startMicrophone());
    EXPECT_TRUE(m_host.isRunning());
    EXPECT_EQ(m_host.startCount(), 1);
    m_host.stop();
    EXPECT_FALSE(m_host.isRunning());
    EXPECT_EQ(m_microphone.sink, nullptr);
    EXPECT_NE(m_log.all().find("input stopped in "), std::string::npos);

    m_microphone.works = false;
    EXPECT_FALSE(m_host.startMicrophone());
    EXPECT_EQ(m_host.startCount(), 1);
    EXPECT_EQ(m_host.lastError(), "no microphone here");
}

TEST_F(TunerHostTest, ReadsTheTestToneWithinOneCent) {
    m_host.setSpectrumEnabled(true);
    ASSERT_TRUE(m_host.startTestTone(440.0f));
    std::array<float, TunerHost::kTunerFields> tuner{};
    std::vector<float> spectrum(TunerHost::kSpectrumFields);
    bool heardPitch = false;
    bool heardSpectrum = false;
    const std::chrono::steady_clock::time_point deadline = std::chrono::steady_clock::now() + std::chrono::seconds(10);
    while ((!heardPitch || !heardSpectrum || tuner[10] < 5.0f) && std::chrono::steady_clock::now() < deadline) {
        heardPitch = (m_host.readTuner(tuner) && tuner[0] == 1.0f) || heardPitch;
        heardSpectrum = m_host.readSpectrum(spectrum) || heardSpectrum;
        std::this_thread::sleep_for(std::chrono::milliseconds(5));
    }
    m_host.stop();
    ASSERT_TRUE(heardPitch);
    EXPECT_TRUE(heardSpectrum);
    EXPECT_NEAR(1200.0 * std::log2(static_cast<double>(tuner[1]) / 440.0), 0.0, 1.0);
    EXPECT_EQ(tuner[2], 69.0f);
}

TEST_F(TunerHostTest, RecordsATakeToANameWithAccentsAndAnEmoji) {
    const std::filesystem::path path = namedFile();
    ASSERT_TRUE(m_host.startMicrophone());
    ASSERT_TRUE(m_host.startTake(path, 10.0));
    EXPECT_EQ(m_host.takeElapsedMs(), 0);
    m_microphone.sink->onAudio(std::vector<float>(48001, 0.5f));
    EXPECT_EQ(m_host.takeElapsedMs(), 1001);  // rounded up
    EXPECT_EQ(m_host.takePeak(), 0.5f);
    EXPECT_EQ(m_host.finishTake(), TunerHost::TakeOutcome::Saved);
    EXPECT_EQ(m_host.takeElapsedMs(), -1);

    ASSERT_TRUE(std::filesystem::exists(path));
    EXPECT_EQ(TunerHost::wavDurationMs(path, m_log), 1001);
    EXPECT_EQ(m_log.all(), "take started\ntake ended: stopped, 48001 frames\n");
    m_host.stop();
    std::filesystem::remove(path);
}

TEST_F(TunerHostTest, ATakeThatEndsByItselfSaysSo) {
    const std::filesystem::path path = namedFile();
    ASSERT_TRUE(m_host.startMicrophone());
    ASSERT_TRUE(m_host.startTake(path, 1.0));
    EXPECT_EQ(m_host.finishTake(), TunerHost::TakeOutcome::NoSound);
    ASSERT_TRUE(m_host.startTake(path, 0.001));
    m_microphone.sink->onAudio(std::vector<float>(100, 0.1f));
    EXPECT_EQ(m_host.finishTake(), TunerHost::TakeOutcome::EndedEarly);
    EXPECT_NE(m_log.all().find("take ended: time limit, 48 frames"), std::string::npos);
    m_host.stop();
    std::filesystem::remove(path);
}

TEST_F(TunerHostTest, LogsNoNameWhenATakeCannotStartOrALengthCannotBeRead) {
    const std::filesystem::path missing =
        std::filesystem::temp_directory_path() / "md_bridge_no_such_folder" / namedFile().filename();
    ASSERT_TRUE(m_host.startMicrophone());
    EXPECT_FALSE(m_host.startTake(missing, 1.0));
    EXPECT_EQ(TunerHost::wavDurationMs(missing, m_log), -1);
    m_host.stop();

    const std::vector<std::pair<LogLevel, std::string>> lines = m_log.lines();
    ASSERT_GE(lines.size(), 2u);
    EXPECT_EQ(lines[0].first, LogLevel::Error);
    EXPECT_EQ(lines[0].second, "take could not start");
    EXPECT_EQ(lines[1].first, LogLevel::Error);
    EXPECT_EQ(lines[1].second.rfind("length not read: ", 0), 0u);
    EXPECT_EQ(m_log.all().find("md_bridge"), std::string::npos);
}

TEST(TunerHostLog, CutsAMessageBeforeAPathOfEitherKind) {
    FakeLog log;
    bridge::logFailure(log, "x failed", "cannot open /home/ann/Music/Gigue.wav");
    bridge::logFailure(log, "x failed", "cannot open C:\\Users\\Ann\\Gigue.wav");
    bridge::logFailure(log, "x failed", "cannot open C:/Users/Ann/Gigue.wav");
    bridge::logFailure(log, "x failed", "cannot open \"\\\\server\\ann\\Gigue.wav\"");
    bridge::logFailure(log, "x failed", "not a file: d:\\Gigue.wav");
    bridge::logFailure(log, "x failed", "I/O error");
    const std::vector<std::pair<LogLevel, std::string>> lines = log.lines();
    ASSERT_EQ(lines.size(), 6u);
    EXPECT_EQ(lines[0].second, "x failed: cannot open <file>");
    EXPECT_EQ(lines[1].second, "x failed: cannot open <file>");
    EXPECT_EQ(lines[2].second, "x failed: cannot open <file>");
    EXPECT_EQ(lines[3].second, "x failed: cannot open \"<file>");
    EXPECT_EQ(lines[4].second, "x failed: not a file: <file>");
    EXPECT_EQ(lines[5].second, "x failed: I/O error");
}
