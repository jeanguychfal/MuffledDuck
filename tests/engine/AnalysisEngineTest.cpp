#include "muffledduck/audio/SyntheticSource.hpp"
#include "muffledduck/dsp/NoteMath.hpp"
#include "muffledduck/dsp/SignalGenerator.hpp"
#include "muffledduck/engine/AnalysisEngine.hpp"
#include "muffledduck/engine/TunerService.hpp"

#include <gtest/gtest.h>

#include <atomic>
#include <chrono>
#include <memory>
#include <thread>
#include <vector>

namespace muffledduck::engine {
namespace {

using profiles::InstrumentId;

constexpr double kSampleRate = 48000.0;

/// Feeds `seconds` of the signal in 256-sample blocks (like an audio callback) and runs the
/// analysis after each block, on this thread: deterministic, no hardware, no threads.
void feed(AnalysisEngine& engine, dsp::SignalGenerator& generator, double seconds) {
    std::vector<float> block(256);
    const std::size_t blocks = static_cast<std::size_t>(seconds * kSampleRate / 256.0);
    for (std::size_t i = 0; i < blocks; ++i) {
        generator.render(block);
        engine.onAudio(block);
        (void)engine.analyzeOnce();
    }
}

std::unique_ptr<AnalysisEngine> makeEngine(InstrumentId instrument) {
    auto engine = std::make_unique<AnalysisEngine>(kSampleRate);
    engine->setInstrument(instrument);
    return engine;
}

TEST(AnalysisEngine, ReadsASaxLikeToneWithItsWrittenNote) {
    auto engine = makeEngine(InstrumentId::TenorSax);
    dsp::SignalGenerator generator(dsp::SignalSpec::saxLike(dsp::frequencyFromMidi(57)), kSampleRate);  // concert A3
    feed(*engine, generator, 0.5);

    ASSERT_TRUE(engine->pollTuner());
    const TunerReading& reading = engine->tuner();
    EXPECT_TRUE(reading.hasPitch);
    EXPECT_EQ(dsp::noteName(reading.midi), "A3");
    EXPECT_EQ(dsp::noteName(reading.writtenMidi), "B4");  // a major ninth up
    EXPECT_NEAR(reading.cents, 0.0f, 2.0f);
    EXPECT_EQ(reading.instrument, InstrumentId::TenorSax);
    EXPECT_FALSE(reading.guitarString != 0);
    EXPECT_GT(reading.levelDb, -20.0f);
    EXPECT_EQ(engine->droppedSamples(), 0u);
}

TEST(AnalysisEngine, PublishesFiftyReadingsPerSecond) {
    auto engine = makeEngine(InstrumentId::Guitar);
    dsp::SignalGenerator generator(dsp::SignalSpec::sine(440.0), kSampleRate);
    feed(*engine, generator, 1.0);
    ASSERT_TRUE(engine->pollTuner());
    EXPECT_NEAR(static_cast<double>(engine->tuner().sequence), 50.0, 1.0);
}

TEST(AnalysisEngine, PublishesTheConfiguredNumberOfReadings) {
    for (const int rate : {20, 100, 200}) {
        auto engine = makeEngine(InstrumentId::Guitar);
        engine->setReadingsPerSecond(rate);
        dsp::SignalGenerator generator(dsp::SignalSpec::sine(440.0), kSampleRate);
        // Blocks smaller than the shortest hop (240 samples at 200 per second): one reading per hop.
        std::vector<float> block(120);
        for (int i = 0; i < 400; ++i) {
            generator.render(block);
            engine->onAudio(block);
            (void)engine->analyzeOnce();
        }
        ASSERT_TRUE(engine->pollTuner());
        EXPECT_NEAR(static_cast<double>(engine->tuner().sequence), rate, 1.0) << rate << " per second";
        EXPECT_EQ(dsp::noteName(engine->tuner().midi), "A4");
    }
}

TEST(AnalysisEngine, ReadingsPerSecondIsClamped) {
    AnalysisEngine engine(kSampleRate);
    EXPECT_EQ(engine.readingsPerSecond(), AnalysisEngine::kDefaultReadingsPerSecond);
    engine.setReadingsPerSecond(1);
    EXPECT_EQ(engine.readingsPerSecond(), AnalysisEngine::kMinReadingsPerSecond);
    engine.setReadingsPerSecond(100000);
    EXPECT_EQ(engine.readingsPerSecond(), AnalysisEngine::kMaxReadingsPerSecond);
}

TEST(AnalysisEngine, NoteHoldLastsTheSameTimeAtAnyRate) {
    auto engine = makeEngine(InstrumentId::Guitar);
    engine->setReadingsPerSecond(200);
    dsp::SignalGenerator generator(dsp::SignalSpec::sine(220.0), kSampleRate);
    feed(*engine, generator, 0.5);
    generator.prepare(dsp::SignalSpec::silence(), kSampleRate);
    feed(*engine, generator, 0.1);  // a short gap: the note stays (8 frames would be only 40 ms here)
    ASSERT_TRUE(engine->pollTuner());
    EXPECT_TRUE(engine->tuner().hasPitch);
    feed(*engine, generator, 0.3);
    ASSERT_TRUE(engine->pollTuner());
    EXPECT_FALSE(engine->tuner().hasPitch);
}

TEST(AnalysisEngine, GuitarModeShowsTheNearestString) {
    auto engine = makeEngine(InstrumentId::Guitar);
    dsp::SignalGenerator generator(dsp::SignalSpec::guitarLike(110.0 * std::pow(2.0, -20.0 / 1200.0)), kSampleRate);
    feed(*engine, generator, 0.5);
    ASSERT_TRUE(engine->pollTuner());
    EXPECT_EQ(engine->tuner().guitarString, 5);
    EXPECT_NEAR(engine->tuner().guitarStringCents, -20.0f, 2.0f);
}

TEST(AnalysisEngine, FrettedNoteShowsNoString) {
    auto engine = makeEngine(InstrumentId::Guitar);
    dsp::SignalGenerator generator(dsp::SignalSpec::guitarLike(440.0), kSampleRate);
    feed(*engine, generator, 0.5);
    ASSERT_TRUE(engine->pollTuner());
    EXPECT_TRUE(engine->tuner().hasPitch);
    EXPECT_EQ(engine->tuner().guitarString, 0);
}

TEST(AnalysisEngine, SilenceHasNoPitch) {
    auto engine = makeEngine(InstrumentId::Guitar);
    dsp::SignalGenerator generator(dsp::SignalSpec::silence(), kSampleRate);
    feed(*engine, generator, 0.5);
    ASSERT_TRUE(engine->pollTuner());
    EXPECT_FALSE(engine->tuner().hasPitch);
    EXPECT_EQ(engine->tuner().levelDb, -120.0f);
}

TEST(AnalysisEngine, A4SettingShiftsTheCents) {
    auto engine = makeEngine(InstrumentId::Guitar);
    engine->setA4Hz(442.0);
    dsp::SignalGenerator generator(dsp::SignalSpec::sine(440.0), kSampleRate);
    feed(*engine, generator, 0.5);
    ASSERT_TRUE(engine->pollTuner());
    EXPECT_NEAR(engine->tuner().cents, -7.85f, 1.0f);
    EXPECT_EQ(engine->tuner().a4Hz, 442.0f);
}

TEST(AnalysisEngine, InstrumentCanChangeWhileRunning) {
    auto engine = makeEngine(InstrumentId::Guitar);
    dsp::SignalGenerator generator(dsp::SignalSpec::guitarLike(110.0), kSampleRate);
    feed(*engine, generator, 0.3);
    engine->setInstrument(InstrumentId::TenorSax);
    generator.prepare(dsp::SignalSpec::saxLike(233.08), kSampleRate);  // concert B-flat 3
    feed(*engine, generator, 0.5);
    ASSERT_TRUE(engine->pollTuner());
    EXPECT_EQ(engine->tuner().instrument, InstrumentId::TenorSax);
    EXPECT_EQ(dsp::noteName(engine->tuner().midi), "A#3");
    EXPECT_EQ(dsp::noteName(engine->tuner().writtenMidi), "C5");  // the sax player's written note
}

/// Plays 440 Hz, then 444 Hz (+16 cents: a small drift, not a new note), one hop at a time, and
/// returns how many readings it takes for the displayed cents to follow the new pitch.
int readingsToFollowASmallDrift(int smoothingFrames) {
    auto engine = makeEngine(InstrumentId::Guitar);
    engine->setSmoothingFrames(smoothingFrames);
    dsp::SignalGenerator generator(dsp::SignalSpec::sine(440.0), kSampleRate);
    std::vector<float> hop(static_cast<std::size_t>(kSampleRate / AnalysisEngine::kDefaultReadingsPerSecond));
    for (int i = 0; i < 40; ++i) {
        generator.render(hop);
        engine->onAudio(hop);
        (void)engine->analyzeOnce();
    }
    generator.prepare(dsp::SignalSpec::sine(444.0), kSampleRate);
    for (int readings = 1; readings <= 60; ++readings) {
        generator.render(hop);
        engine->onAudio(hop);
        EXPECT_TRUE(engine->analyzeOnce());
        if (engine->pollTuner() && engine->tuner().cents > 10.0f) {
            return readings;
        }
    }
    return 1000;
}

TEST(AnalysisEngine, SmoothingSetsHowFastTheReadingFollows) {
    const int fast = readingsToFollowASmallDrift(AnalysisEngine::kMinSmoothingFrames);
    const int normal = readingsToFollowASmallDrift(AnalysisEngine::kDefaultSmoothingFrames);
    const int slow = readingsToFollowASmallDrift(AnalysisEngine::kMaxSmoothingFrames);
    // A median of N follows a step after about N / 2 readings.
    EXPECT_LE(fast, 5);
    EXPECT_GT(normal, fast + 5);
    EXPECT_GT(slow, normal + 10);
    EXPECT_LT(slow, 40);
}

TEST(AnalysisEngine, SmoothingIsClamped) {
    AnalysisEngine engine(kSampleRate);
    EXPECT_EQ(engine.smoothingFrames(), 20);
    engine.setSmoothingFrames(0);
    EXPECT_EQ(engine.smoothingFrames(), 5);
    engine.setSmoothingFrames(1000);
    EXPECT_EQ(engine.smoothingFrames(), 50);
}

TEST(AnalysisEngine, SpectrumOnlyWhenEnabled) {
    auto engine = makeEngine(InstrumentId::Guitar);
    dsp::SignalGenerator generator(dsp::SignalSpec::saxLike(220.0), kSampleRate);
    feed(*engine, generator, 0.3);
    EXPECT_FALSE(engine->pollSpectrum());

    engine->setSpectrumEnabled(true);
    feed(*engine, generator, 0.3);
    ASSERT_TRUE(engine->pollSpectrum());
    const SpectrumSnapshot& spectrum = engine->spectrum();
    EXPECT_EQ(spectrum.numBins, 8192u / 2 + 1);
    EXPECT_NEAR(spectrum.binHz, 48000.0f / 8192.0f, 1e-3f);
    EXPECT_NEAR(spectrum.fundamentalHz, 220.0f, 1.0f);
    // The sax-like tone has its 2nd harmonic louder than the fundamental.
    EXPECT_GT(spectrum.harmonicLevelsDb[1], spectrum.harmonicLevelsDb[0]);
    ASSERT_GT(spectrum.numPeaks, 2u);
    EXPECT_NEAR(spectrum.peaks[0].frequencyHz, 440.0f, 3.0f);

    engine->setSpectrumEnabled(false);
    const std::uint64_t sequence = spectrum.sequence;
    feed(*engine, generator, 0.2);
    EXPECT_FALSE(engine->pollSpectrum());
    EXPECT_EQ(engine->spectrum().sequence, sequence);
}

TEST(AnalysisEngine, CountsDroppedSamplesWhenAnalysisFallsBehind) {
    auto engine = makeEngine(InstrumentId::Guitar);
    const std::vector<float> block(4096, 0.1f);
    for (std::size_t i = 0; i < AnalysisEngine::kRingCapacity / 4096 + 3; ++i) {
        engine->onAudio(block);
    }
    EXPECT_EQ(engine->droppedSamples(), 3u * 4096u);
    EXPECT_TRUE(engine->analyzeOnce());
}

TEST(AnalysisEngine, PrepareForANewSampleRate) {
    auto engine = makeEngine(InstrumentId::Guitar);
    engine->prepare(44100.0);
    EXPECT_EQ(engine->sampleRate(), 44100.0);
    dsp::SignalGenerator generator(dsp::SignalSpec::sine(440.0), 44100.0);
    std::vector<float> block(256);
    for (int i = 0; i < 100; ++i) {
        generator.render(block);
        engine->onAudio(block);
        (void)engine->analyzeOnce();
    }
    ASSERT_TRUE(engine->pollTuner());
    EXPECT_EQ(engine->tuner().midi, 69);
    EXPECT_NEAR(engine->tuner().cents, 0.0f, 1.0f);
}

TEST(AnalysisEngine, ThreadWakesWhenAHopOfAudioArrives) {
    auto engine = makeEngine(InstrumentId::Guitar);
    engine->startThread();
    std::this_thread::sleep_for(std::chrono::milliseconds(20));  // asleep, waiting for audio
    EXPECT_FALSE(engine->pollTuner());

    const std::size_t hop = static_cast<std::size_t>(kSampleRate / AnalysisEngine::kDefaultReadingsPerSecond);
    const std::vector<float> almostAHop(hop - 1, 0.1f);
    engine->onAudio(almostAHop);
    std::this_thread::sleep_for(std::chrono::milliseconds(20));
    EXPECT_FALSE(engine->pollTuner()) << "analyzed before a whole hop arrived";

    const std::vector<float> lastSample(1, 0.1f);
    engine->onAudio(lastSample);
    bool published = false;
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(2);
    while (!published && std::chrono::steady_clock::now() < deadline) {
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
        published = engine->pollTuner();
    }
    EXPECT_TRUE(published);
    engine->stopThread();  // must not hang while the thread waits for more audio
    EXPECT_FALSE(engine->isThreadRunning());
}

TEST(AnalysisEngine, StopsWhileWaitingForAudio) {
    auto engine = makeEngine(InstrumentId::Guitar);
    for (int i = 0; i < 20; ++i) {
        engine->startThread();
        engine->stopThread();
    }
    EXPECT_FALSE(engine->isThreadRunning());
}

/// stopThread() must return even when it runs while the analysis thread is about to go to sleep. The
/// window is only a few instructions wide, so this needs many starts and stops, stopped after varying
/// delays so that some land while the new thread is entering its loop.
TEST(AnalysisEngine, QuickStartsAndStopsNeverHang) {
    constexpr int kCycles = 30000;
    struct State {
        AnalysisEngine engine{kSampleRate};
        std::atomic<int> cycles{0};
    };
    // Shared: after a hang, the stuck thread is left behind and still uses this.
    const std::shared_ptr<State> state = std::make_shared<State>();
    std::thread worker([state] {
        for (int i = 0; i < kCycles; ++i) {
            state->engine.startThread();
            // Busy wait, 0 to 100 us: sleeping is far too coarse for this.
            const auto stopAt = std::chrono::steady_clock::now() + std::chrono::nanoseconds((i * 137) % 100000);
            while (std::chrono::steady_clock::now() < stopAt) {
            }
            state->engine.stopThread();
            state->cycles = i + 1;
        }
    });

    // A limit on the time without progress, not on the whole loop: slow machines must not fail.
    int seen = 0;
    auto lastProgress = std::chrono::steady_clock::now();
    while (seen < kCycles && std::chrono::steady_clock::now() - lastProgress < std::chrono::seconds(10)) {
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
        const int now = state->cycles.load();
        if (now != seen) {
            seen = now;
            lastProgress = std::chrono::steady_clock::now();
        }
    }
    if (seen < kCycles) {
        worker.detach();
        FAIL() << "stopThread() did not return after " << seen << " starts and stops";
    }
    worker.join();
    EXPECT_FALSE(state->engine.isThreadRunning());
}

TEST(TunerService, RunsWithASyntheticSourceOnRealThreads) {
    TunerService service;
    service.engine().setInstrument(InstrumentId::Guitar);
    ASSERT_TRUE(service.start(std::make_unique<audio::SyntheticSource>(dsp::SignalSpec::sine(329.63), kSampleRate)));
    EXPECT_TRUE(service.isRunning());
    EXPECT_TRUE(service.engine().isThreadRunning());

    bool found = false;
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(3);
    while (!found && std::chrono::steady_clock::now() < deadline) {
        std::this_thread::sleep_for(std::chrono::milliseconds(20));
        if (service.engine().pollTuner() && service.engine().tuner().hasPitch) {
            found = dsp::noteName(service.engine().tuner().midi) == "E4";
        }
    }
    EXPECT_TRUE(found);

    // The source can change while running (the UIs' test-tone slider does this).
    auto* synthetic = dynamic_cast<audio::SyntheticSource*>(service.source());
    ASSERT_NE(synthetic, nullptr);
    synthetic->setSpec(dsp::SignalSpec::sine(110.0));
    bool changed = false;
    const auto secondDeadline = std::chrono::steady_clock::now() + std::chrono::seconds(3);
    while (!changed && std::chrono::steady_clock::now() < secondDeadline) {
        std::this_thread::sleep_for(std::chrono::milliseconds(20));
        if (service.engine().pollTuner() && service.engine().tuner().hasPitch) {
            changed = dsp::noteName(service.engine().tuner().midi) == "A2";
        }
    }
    EXPECT_TRUE(changed);

    service.stop();
    EXPECT_FALSE(service.isRunning());
    EXPECT_FALSE(service.engine().isThreadRunning());
    EXPECT_EQ(service.engine().droppedSamples(), 0u);
}

}  // namespace
}  // namespace muffledduck::engine
