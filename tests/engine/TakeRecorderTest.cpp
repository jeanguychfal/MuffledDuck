#include "muffledduck/audio/SplitSink.hpp"
#include "muffledduck/audio/SyntheticSource.hpp"
#include "muffledduck/dsp/SignalGenerator.hpp"
#include "muffledduck/engine/TakeRecorder.hpp"
#include "muffledduck/engine/TunerService.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <memory>
#include <numbers>
#include <span>
#include <thread>
#include <vector>

#ifdef __linux__
#include <sys/resource.h>
#include <csignal>
#endif

using namespace muffledduck;
using engine::TakeEnd;
using engine::TakeRecorder;
using engine::TakeResult;
using std::chrono::milliseconds;

namespace {

std::filesystem::path tempPath(const char* name) { return std::filesystem::temp_directory_path() / name; }

std::vector<float> readMono(const std::filesystem::path& path) {
    io::WavData read = io::readWav(path);
    EXPECT_EQ(read.buffer.numChannels(), 1u);
    const std::span<float> samples = read.buffer.channel(0);
    return std::vector<float>(samples.begin(), samples.end());
}

/// Every value is exact in 24 bits, and neighbours differ, so a skipped or repeated sample shows.
std::vector<float> ramp(std::size_t length) {
    std::vector<float> samples(length);
    for (std::size_t i = 0; i < length; ++i) {
        samples[i] = static_cast<float>(static_cast<int>(i % 65536U) - 32768) / 32768.0f;
    }
    return samples;
}

/// Waits for something another thread does; false after 10 s.
template <typename Condition>
bool waitFor(Condition condition) {
    const std::chrono::steady_clock::time_point deadline = std::chrono::steady_clock::now() + std::chrono::seconds(10);
    while (!condition()) {
        if (std::chrono::steady_clock::now() > deadline) {
            return false;
        }
        std::this_thread::sleep_for(milliseconds(5));
    }
    return true;
}

class RecordingSink final : public audio::IAudioSink {
public:
    void prepare(double sampleRate) override { m_sampleRate = sampleRate; }
    void onAudio(std::span<const float> mono) noexcept override {
        m_samples.insert(m_samples.end(), mono.begin(), mono.end());
        m_count.fetch_add(mono.size());
    }

    double m_sampleRate = 0.0;
    std::vector<float> m_samples;
    std::atomic<std::size_t> m_count{0};
};

#ifdef __linux__
/// Makes every write past `bytes` fail, as a full disk does.
class FileSizeLimit {
public:
    explicit FileSizeLimit(rlim_t bytes) {
        EXPECT_EQ(getrlimit(RLIMIT_FSIZE, &m_previous), 0);
        rlimit limited = m_previous;
        limited.rlim_cur = bytes;
        m_previousHandler = std::signal(SIGXFSZ, SIG_IGN);
        EXPECT_EQ(setrlimit(RLIMIT_FSIZE, &limited), 0);
    }
    ~FileSizeLimit() {
        setrlimit(RLIMIT_FSIZE, &m_previous);
        std::signal(SIGXFSZ, m_previousHandler);
    }
    FileSizeLimit(const FileSizeLimit&) = delete;
    FileSizeLimit& operator=(const FileSizeLimit&) = delete;

private:
    rlimit m_previous{};
    void (*m_previousHandler)(int) = nullptr;
};
#endif

}  // namespace

TEST(TakeRecorder, ARampPushedByAnotherThreadArrivesWhole) {
    const std::filesystem::path path = tempPath("md_take_ramp.wav");
    // More than the ring holds, so that it wraps, and several writer periods.
    const std::vector<float> sent = ramp(TakeRecorder::kRingCapacity + 40000U);
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    ASSERT_TRUE(recorder.start(path));

    std::thread audioThread([&recorder, &sent] {
        std::size_t position = 0;
        std::size_t size = 1;
        while (position < sent.size()) {
            const std::size_t count = std::min(size, sent.size() - position);
            recorder.onAudio(std::span<const float>(sent).subspan(position, count));
            position += count;
            size = size * 7U % 1000U + 1U;  // 1 to 1000
            std::this_thread::sleep_for(milliseconds(2));
        }
    });
    audioThread.join();
    EXPECT_TRUE(recorder.isActive());
    EXPECT_DOUBLE_EQ(recorder.seconds(), static_cast<double>(sent.size()) / 48000.0);
    const TakeResult result = recorder.finish();

    EXPECT_EQ(result.end, TakeEnd::Stopped);
    EXPECT_EQ(result.numFrames, sent.size());
    EXPECT_FALSE(recorder.isActive());
    EXPECT_EQ(readMono(path), sent);
    std::filesystem::remove(path);
}

TEST(TakeRecorder, WritesTheFileWhileTheTakeGoesOn) {
    const std::filesystem::path path = tempPath("md_take_growing.wav");
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    ASSERT_TRUE(recorder.start(path));
    recorder.onAudio(ramp(1000));

    // The samples are written before the counts of the header: the size can be right while the file says 0 frames.
    ASSERT_TRUE(waitFor([&path] {
        if (std::filesystem::file_size(path) != 44U + 3000U) {
            return false;
        }
        try {
            return readMono(path).size() == 1000U;
        } catch (const io::WavError&) {
            return false;  // read while the header was being written: not yet
        }
    }));
    EXPECT_EQ(readMono(path), ramp(1000));
    EXPECT_EQ(recorder.finish().numFrames, 1000u);
    std::filesystem::remove(path);
}

TEST(TakeRecorder, KeepsNothingBetweenTakes) {
    const std::filesystem::path path = tempPath("md_take_twice.wav");
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    recorder.onAudio(std::vector<float>{0.5f});
    ASSERT_TRUE(recorder.start(path));
    recorder.onAudio(std::vector<float>{0.25f});
    EXPECT_EQ(recorder.finish().numFrames, 1u);
    recorder.onAudio(std::vector<float>{0.5f});
    EXPECT_DOUBLE_EQ(recorder.seconds(), 1.0 / 48000.0);

    ASSERT_TRUE(recorder.start(path));
    EXPECT_DOUBLE_EQ(recorder.seconds(), 0.0);
    recorder.onAudio(std::vector<float>{-0.25f});
    EXPECT_EQ(recorder.finish().numFrames, 1u);

    EXPECT_EQ(readMono(path), std::vector<float>{-0.25f});
    std::filesystem::remove(path);
}

TEST(TakeRecorder, RefusesToStart) {
    const std::filesystem::path path = tempPath("md_take_refused.wav");
    std::filesystem::remove(path);
    TakeRecorder recorder;
    EXPECT_FALSE(recorder.start(path));  // no input was prepared
    EXPECT_FALSE(std::filesystem::exists(path));
    EXPECT_EQ(recorder.finish().end, TakeEnd::None);

    recorder.prepare(48000.0);
    EXPECT_FALSE(recorder.start(tempPath("md_no_such_directory") / "take.wav"));
    EXPECT_FALSE(recorder.isActive());

    ASSERT_TRUE(recorder.start(path));
    const std::filesystem::path second = tempPath("md_take_refused_second.wav");
    std::filesystem::remove(second);
    EXPECT_FALSE(recorder.start(second));  // the first take is still active
    EXPECT_FALSE(std::filesystem::exists(second));
    recorder.prepare(48000.0);
    EXPECT_FALSE(recorder.start(second));  // it ended, but was not collected
    EXPECT_NE(recorder.finish().end, TakeEnd::None);
    EXPECT_EQ(recorder.finish().end, TakeEnd::None);
    std::filesystem::remove(path);
}

TEST(TakeRecorder, TheDestructorFinishesTheTake) {
    const std::filesystem::path path = tempPath("md_take_destroyed.wav");
    {
        TakeRecorder recorder;
        recorder.prepare(48000.0);
        ASSERT_TRUE(recorder.start(path));
        recorder.onAudio(ramp(500));
    }
    EXPECT_EQ(readMono(path), ramp(500));
    std::filesystem::remove(path);
}

TEST(TakeRecorder, ReportsThePeakSinceTheLastCall) {
    TakeRecorder recorder;  // no take: the meter works without one
    recorder.prepare(48000.0);
    std::vector<float> sine(4800);
    for (std::size_t i = 0; i < sine.size(); ++i) {
        sine[i] =
            static_cast<float>(0.1 * std::sin(2.0 * std::numbers::pi * 1000.0 * static_cast<double>(i) / 48000.0));
    }
    recorder.onAudio(sine);
    recorder.onAudio(std::vector<float>(100, 0.0f));

    EXPECT_NEAR(20.0f * std::log10(recorder.takePeak()), -20.0f, 0.1f);
    EXPECT_EQ(recorder.takePeak(), 0.0f);
    recorder.onAudio(std::vector<float>{0.25f, -0.5f});
    EXPECT_EQ(recorder.takePeak(), 0.5f);
}

TEST(TakeRecorder, StopsAtTheTimeLimit) {
    const std::filesystem::path path = tempPath("md_take_limit.wav");
    const std::vector<float> sent = ramp(30000);
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    ASSERT_TRUE(recorder.start(path, {.maxSeconds = 0.5}));
    for (std::size_t position = 0; position < sent.size(); position += 1000) {
        recorder.onAudio(std::span<const float>(sent).subspan(position, 1000));
    }
    EXPECT_FALSE(recorder.isActive());
    EXPECT_DOUBLE_EQ(recorder.seconds(), 0.5);
    const TakeResult result = recorder.finish();

    EXPECT_EQ(result.end, TakeEnd::TimeLimit);
    EXPECT_EQ(result.numFrames, 24000u);
    EXPECT_EQ(readMono(path), ramp(24000));
    std::filesystem::remove(path);
}

TEST(TakeRecorder, AFullRingEndsTheTakeAndKeepsWhatCameBefore) {
    const std::filesystem::path path = tempPath("md_take_overrun.wav");
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    ASSERT_TRUE(recorder.start(path));
    recorder.onAudio(ramp(2U * TakeRecorder::kRingCapacity));
    EXPECT_FALSE(recorder.isActive());
    recorder.onAudio(ramp(100));
    const TakeResult result = recorder.finish();

    EXPECT_EQ(result.end, TakeEnd::WriteFailed);
    EXPECT_EQ(result.numFrames, TakeRecorder::kRingCapacity);
    EXPECT_EQ(readMono(path), ramp(TakeRecorder::kRingCapacity));
    std::filesystem::remove(path);
}

#ifdef __linux__
TEST(TakeRecorder, AFailedWriteEndsTheTakeAndLeavesAReadableFile) {
    const std::filesystem::path path = tempPath("md_take_disk_full.wav");
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    {
        const FileSizeLimit limit(100000);
        ASSERT_TRUE(recorder.start(path));
        recorder.onAudio(ramp(1000));
        ASSERT_TRUE(waitFor([&path] { return std::filesystem::file_size(path) == 44U + 3000U; }));
        recorder.onAudio(ramp(48000));
        ASSERT_TRUE(waitFor([&recorder] { return !recorder.isActive(); }));
        const TakeResult result = recorder.finish();

        EXPECT_EQ(result.end, TakeEnd::WriteFailed);
        EXPECT_EQ(result.numFrames, 1000u);
        EXPECT_DOUBLE_EQ(recorder.seconds(), 1000.0 / 48000.0);
    }
    EXPECT_EQ(readMono(path), ramp(1000));
    std::filesystem::remove(path);
}

TEST(TakeRecorder, AFailedLastWriteIsReportedByFinish) {
    const std::filesystem::path path = tempPath("md_take_last_write.wav");
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    {
        const FileSizeLimit limit(100000);
        ASSERT_TRUE(recorder.start(path));
        recorder.onAudio(ramp(48000));
        const TakeResult result = recorder.finish();

        EXPECT_EQ(result.end, TakeEnd::WriteFailed);
        EXPECT_EQ(result.numFrames, 0u);
    }
    EXPECT_TRUE(readMono(path).empty());
    std::filesystem::remove(path);
}

TEST(TakeRecorder, AFileThatCannotBeWrittenIsNotLeftBehind) {
    const std::filesystem::path path = tempPath("md_take_no_header.wav");
    std::filesystem::remove(path);
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    const FileSizeLimit limit(10);  // the file is created, its header is not

    EXPECT_FALSE(recorder.start(path));
    EXPECT_FALSE(recorder.isActive());
    EXPECT_FALSE(std::filesystem::exists(path));
}
#endif

TEST(TakeRecorder, ANewInputEndsTheTake) {
    const std::filesystem::path path = tempPath("md_take_reopened.wav");
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    ASSERT_TRUE(recorder.start(path));
    recorder.onAudio(ramp(100));
    recorder.prepare(44100.0);
    EXPECT_FALSE(recorder.isActive());
    recorder.onAudio(ramp(100));
    const TakeResult result = recorder.finish();

    EXPECT_EQ(result.end, TakeEnd::InputChanged);
    EXPECT_EQ(result.numFrames, 100u);
    EXPECT_EQ(io::readWav(path).sampleRate, 48000.0);
    EXPECT_DOUBLE_EQ(recorder.seconds(), 100.0 / 48000.0);
    std::filesystem::remove(path);
}

TEST(TakeRecorder, ASilentInputEndsTheTake) {
    const std::filesystem::path path = tempPath("md_take_no_input.wav");
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    ASSERT_TRUE(recorder.start(path, {.inputTimeoutSeconds = 0.2}));
    ASSERT_TRUE(waitFor([&recorder] { return !recorder.isActive(); }));
    const TakeResult result = recorder.finish();

    EXPECT_EQ(result.end, TakeEnd::NoInput);
    EXPECT_EQ(result.numFrames, 0u);
    std::filesystem::remove(path);
}

TEST(TakeRecorder, SoundThatKeepsComingDoesNotTimeOut) {
    const std::filesystem::path path = tempPath("md_take_input.wav");
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    ASSERT_TRUE(recorder.start(path, {.inputTimeoutSeconds = 0.9}));
    for (int i = 0; i < 40; ++i) {  // at least 2 s
        recorder.onAudio(ramp(10));
        std::this_thread::sleep_for(milliseconds(50));
    }
    EXPECT_EQ(recorder.finish().end, TakeEnd::Stopped);
    std::filesystem::remove(path);
}

TEST(TakeRecorder, EveryThreadAtOnce) {
    const std::filesystem::path path = tempPath("md_take_threads.wav");
    TakeRecorder recorder;
    recorder.prepare(48000.0);
    std::atomic<bool> running{true};

    std::thread audioThread([&recorder, &running] {
        const std::vector<float> block(192, 0.5f);
        while (running.load()) {
            recorder.onAudio(block);
            std::this_thread::sleep_for(std::chrono::microseconds(200));
        }
    });
    std::thread uiThread([&recorder, &running] {
        while (running.load()) {
            EXPECT_LE(recorder.takePeak(), 0.5f);
            EXPECT_GE(recorder.seconds(), 0.0);
            static_cast<void>(recorder.isActive());
            std::this_thread::sleep_for(std::chrono::microseconds(300));
        }
    });

    for (int take = 0; take < 30; ++take) {
        ASSERT_TRUE(recorder.start(path, {.maxSeconds = take % 3 == 0 ? 0.02 : 1800.0}));
        std::this_thread::sleep_for(milliseconds(take % 5));
        if (take % 4 == 0) {
            recorder.prepare(48000.0);  // as Oboe's error thread does, but here beside a running stream
        }
        const TakeResult result = recorder.finish();
        EXPECT_NE(result.end, TakeEnd::None);
        EXPECT_NE(result.end, TakeEnd::WriteFailed);
        const std::vector<float> read = readMono(path);
        EXPECT_EQ(read.size(), result.numFrames);
        EXPECT_TRUE(result.numFrames % 192U == 0U || result.end == TakeEnd::TimeLimit);
        EXPECT_TRUE(std::all_of(read.begin(), read.end(), [](float sample) { return sample == 0.5f; }));
    }
    running = false;
    audioThread.join();
    uiThread.join();
    std::filesystem::remove(path);
}

TEST(SplitSink, SendsTheSameBlocksToBothSinks) {
    RecordingSink first;
    RecordingSink second;
    audio::SplitSink split(first, &second);
    split.prepare(44100.0);
    split.onAudio(std::vector<float>{0.5f, -0.5f});
    split.onAudio(std::vector<float>{0.25f});

    const std::vector<float> expected{0.5f, -0.5f, 0.25f};
    EXPECT_EQ(first.m_sampleRate, 44100.0);
    EXPECT_EQ(second.m_sampleRate, 44100.0);
    EXPECT_EQ(first.m_samples, expected);
    EXPECT_EQ(second.m_samples, expected);
}

TEST(SplitSink, WorksWithoutASecondSink) {
    RecordingSink first;
    audio::SplitSink split(first);
    split.prepare(48000.0);
    split.onAudio(std::vector<float>{0.5f});

    EXPECT_EQ(first.m_sampleRate, 48000.0);
    EXPECT_EQ(first.m_samples, std::vector<float>{0.5f});
}

TEST(TunerService, FeedsTheTapBesideTheAnalysis) {
    RecordingSink tap;
    engine::TunerService service(&tap);
    ASSERT_TRUE(service.start(std::make_unique<audio::SyntheticSource>(dsp::SignalSpec{})));
    ASSERT_TRUE(waitFor([&tap, &service] { return tap.m_count.load() > 0 && service.engine().receivedSamples() > 0; }));
    service.stop();

    EXPECT_EQ(tap.m_sampleRate, service.engine().sampleRate());
    EXPECT_EQ(tap.m_count.load(), service.engine().receivedSamples());
}
