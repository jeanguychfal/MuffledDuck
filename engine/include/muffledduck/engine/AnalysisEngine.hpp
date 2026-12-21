#pragma once

#include "muffledduck/audio/IAudioSink.hpp"
#include "muffledduck/dsp/PitchStabilizer.hpp"
#include "muffledduck/dsp/SpectrumAnalyzer.hpp"
#include "muffledduck/dsp/YinPitchDetector.hpp"
#include "muffledduck/engine/Readings.hpp"
#include "muffledduck/engine/SpscRingBuffer.hpp"
#include "muffledduck/engine/TripleBuffer.hpp"
#include "muffledduck/profiles/InstrumentProfile.hpp"

#include <atomic>
#include <cstdint>
#include <mutex>
#include <span>
#include <thread>
#include <vector>

namespace muffledduck::engine {

/// The glue between an audio input and the UIs.
///
///   audio thread     onAudio(): copies samples into a lock-free ring buffer and, once a hop of
///                    new audio is in, wakes the analysis thread. Nothing else.
///   analysis thread  analyzeOnce() (in a loop started by startThread()): sleeps until woken,
///                    takes new samples,
///                    runs YIN + stabilizer (always) and the FFT spectrum (only when enabled),
///                    publishes the results through lock-free triple buffers.
///   UI thread        pollTuner()/tuner(), pollSpectrum()/spectrum(): read the latest results;
///                    setInstrument(), setA4Hz(), setSpectrumEnabled(): commands, any time.
///
/// The engine knows nothing about where audio comes from (IAudioSource) or how it is shown.
class AnalysisEngine final : public audio::IAudioSink {
public:
    /// Readings (analysis frames) per second: the default gives a new reading every 20 ms.
    static constexpr int kDefaultReadingsPerSecond = 50;
    static constexpr int kMinReadingsPerSecond = 10;
    static constexpr int kMaxReadingsPerSecond = 200;
    /// Readings combined by the stabilizer's median (20 = 400 ms at 50 readings per second).
    static constexpr int kDefaultSmoothingFrames = 20;
    static constexpr int kMinSmoothingFrames = 5;
    static constexpr int kMaxSmoothingFrames = static_cast<int>(dsp::MedianFilter::kMaxLength);  // 50
    static constexpr std::size_t kRingCapacity = std::size_t{1} << 17;  // 2.7 s at 48 kHz

    explicit AnalysisEngine(double sampleRate = 48000.0);
    ~AnalysisEngine() override;

    AnalysisEngine(const AnalysisEngine&) = delete;
    AnalysisEngine& operator=(const AnalysisEngine&) = delete;

    // ---- IAudioSink ----
    /// Resizes for a new sample rate and clears all audio. Call while no source is delivering audio.
    void prepare(double sampleRate) override;
    void onAudio(std::span<const float> mono) noexcept override;

    // ---- commands (any thread) ----
    void setInstrument(profiles::InstrumentId instrument) noexcept;
    void setA4Hz(double a4Hz) noexcept;
    void setSpectrumEnabled(bool enabled) noexcept;
    /// Readings combined by the stabilizer's median, clamped to
    /// kMinSmoothingFrames..kMaxSmoothingFrames. Longer = a steadier needle that follows the pitch more
    /// slowly; a new note (a jump of more than 150 cents) still shows at once.
    void setSmoothingFrames(int frames) noexcept;
    [[nodiscard]] int smoothingFrames() const noexcept;
    /// How often the pitch (and the spectrum, when enabled) is analyzed, clamped to
    /// kMinReadingsPerSecond..kMaxReadingsPerSecond. More = a reading sooner after the sound and a
    /// smoother line, for more CPU. The window length (the main delay) does not change.
    void setReadingsPerSecond(int readingsPerSecond) noexcept;
    [[nodiscard]] int readingsPerSecond() const noexcept;
    [[nodiscard]] profiles::InstrumentId instrument() const noexcept;
    [[nodiscard]] double a4Hz() const noexcept;
    [[nodiscard]] bool spectrumEnabled() const noexcept;

    // ---- analysis ----
    /// Consumes the samples received so far; if at least one hop (1/50 s) of new audio arrived,
    /// analyzes the most recent window and publishes. Returns true if it published.
    /// Called by the analysis thread, or directly by tests and offline tools (no thread then).
    bool analyzeOnce();
    void startThread();
    void stopThread();
    [[nodiscard]] bool isThreadRunning() const noexcept { return m_threadRunning.load(); }

    // ---- results (one reader thread) ----
    /// Takes the newest tuner reading; true if it is new since the last call.
    bool pollTuner() noexcept { return m_tuner.update(); }
    [[nodiscard]] const TunerReading& tuner() const noexcept { return m_tuner.read(); }
    bool pollSpectrum() noexcept { return m_spectrum.update(); }
    [[nodiscard]] const SpectrumSnapshot& spectrum() const noexcept { return m_spectrum.read(); }

    // ---- diagnostics ----
    [[nodiscard]] double sampleRate() const noexcept { return m_sampleRate.load(); }
    [[nodiscard]] std::uint64_t receivedSamples() const noexcept { return m_received.load(); }
    /// Samples lost because the analysis fell behind (ring buffer full). Should stay 0.
    [[nodiscard]] std::uint64_t droppedSamples() const noexcept { return m_dropped.load(); }
    [[nodiscard]] std::size_t analysisWindowSize() const noexcept;
    [[nodiscard]] std::size_t spectrumFftSize() const noexcept;

private:
    void configureLocked(profiles::InstrumentId instrument);
    void configureStabilizerLocked(int smoothingFrames, int readingsPerSecond);
    void drainRingLocked();
    void analyzeLocked();
    void runThread();

    std::atomic<double> m_sampleRate;
    std::atomic<int> m_instrument{static_cast<int>(profiles::InstrumentId::Guitar)};
    std::atomic<double> m_a4Hz{440.0};
    std::atomic<bool> m_spectrumEnabled{false};
    std::atomic<int> m_smoothingFrames{kDefaultSmoothingFrames};
    std::atomic<int> m_readingsPerSecond{kDefaultReadingsPerSecond};

    SpscRingBuffer<float> m_ring{kRingCapacity};
    std::atomic<std::size_t> m_hopSize{960};  ///< Samples per analysis frame; set by prepare().
    std::atomic<std::uint64_t> m_received{0};
    std::atomic<std::uint64_t> m_dropped{0};

    // Analysis state: touched only under m_analysisMutex (analysis thread or prepare()).
    std::mutex m_analysisMutex;
    profiles::InstrumentId m_configuredInstrument = profiles::InstrumentId::Guitar;
    int m_configuredSmoothing = 0;
    int m_configuredReadingsPerSecond = 0;
    std::vector<float> m_history;  ///< The latest samples, oldest first.
    std::size_t m_historyFilled = 0;
    std::vector<float> m_drainBuffer;
    std::size_t m_samplesSinceAnalysis = 0;
    dsp::YinPitchDetector m_yin;
    dsp::PitchStabilizer m_stabilizer;
    dsp::SpectrumAnalyzer m_spectrumAnalyzer;
    std::uint64_t m_sequence = 0;

    TripleBuffer<TunerReading> m_tuner;
    TripleBuffer<SpectrumSnapshot> m_spectrum;

    std::atomic<bool> m_threadRunning{false};
    /// Bumped (and notified) by the audio thread for every hop of new audio, and by stopThread().
    /// The analysis thread sleeps on it with std::atomic::wait (a futex: no lock, never blocks the
    /// audio thread, and only a system call when the analysis thread is actually asleep).
    std::atomic<std::uint32_t> m_wakeups{0};
    std::thread m_thread;
};

}  // namespace muffledduck::engine
