#pragma once

#include "muffledduck/engine/TunerService.hpp"

#include <atomic>
#include <cstddef>
#include <mutex>
#include <span>
#include <string>

namespace muffledduck::android {

/// What the JNI bridge talks to: one TunerService fed by the microphone (Oboe) or a test tone.
/// Results are packed into float arrays so Kotlin reads them without creating objects.
class TunerHost {
public:
    // Layout of the tuner array (see TunerReading.kt, which must match).
    static constexpr std::size_t kTunerFields = 11;
    // Spectrum array: [bandMaxHz, fundamentalHz, sequence, bandCount, bands..., harmonics...].
    static constexpr std::size_t kSpectrumHeader = 4;
    static constexpr std::size_t kSpectrumFields =
        kSpectrumHeader + engine::SpectrumSnapshot::kBands + engine::SpectrumSnapshot::kMaxHarmonics;

    bool startMicrophone();
    bool startTestTone(float frequencyHz);
    void setTestTone(float frequencyHz);
    void stop();
    [[nodiscard]] bool isRunning();

    void setInstrument(int instrument) noexcept;
    void setA4Hz(float a4Hz) noexcept { m_service.engine().setA4Hz(a4Hz); }
    void setSmoothingFrames(int frames) noexcept { m_service.engine().setSmoothingFrames(frames); }
    void setReadingsPerSecond(int rate) noexcept { m_service.engine().setReadingsPerSecond(rate); }
    void setSpectrumEnabled(bool enabled) noexcept { m_service.engine().setSpectrumEnabled(enabled); }

    /// Writes the newest reading if there is a new one. Returns true if it wrote.
    bool readTuner(std::span<float> out);
    bool readSpectrum(std::span<float> out);

    [[nodiscard]] double sampleRate() noexcept { return m_service.engine().sampleRate(); }
    [[nodiscard]] long long receivedSamples() noexcept { return static_cast<long long>(m_service.engine().receivedSamples()); }
    [[nodiscard]] long long droppedSamples() noexcept { return static_cast<long long>(m_service.engine().droppedSamples()); }
    /// How many times an input was started: lets tests check that rotating the screen does not restart it.
    [[nodiscard]] int startCount() const noexcept { return m_startCount.load(); }
    [[nodiscard]] std::string lastError();

private:
    std::mutex m_mutex;  // JNI calls can come from different threads
    engine::TunerService m_service;
    std::atomic<int> m_startCount{0};
};

}  // namespace muffledduck::android
