#pragma once

#include "muffledduck/audio/IAudioSource.hpp"
#include "muffledduck/bridge/ILog.hpp"
#include "muffledduck/engine/TakeRecorder.hpp"
#include "muffledduck/engine/TunerService.hpp"

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <functional>
#include <memory>
#include <mutex>
#include <span>
#include <string>

namespace muffledduck::bridge {

/// What the JNI bridge talks to: one TunerService fed by the microphone or a test tone.
/// Results are packed into float arrays so Kotlin reads them without creating objects.
class TunerHost {
public:
    // Layout of the tuner array (see TunerReading.kt, which must match).
    static constexpr std::size_t kTunerFields = 11;
    // Spectrum array: [bandMaxHz, fundamentalHz, sequence, bandCount, bands..., harmonics...].
    static constexpr std::size_t kSpectrumHeader = 4;
    static constexpr std::size_t kSpectrumFields =
        kSpectrumHeader + engine::SpectrumSnapshot::kBands + engine::SpectrumSnapshot::kMaxHarmonics;
    /// How a take ended (see TakeResult in RecorderEngine.kt, whose order this must match).
    enum class TakeOutcome { NoSound, Saved, EndedEarly };

    using MicrophoneFactory = std::function<std::unique_ptr<audio::IAudioSource>()>;
    /// microphone makes a new input for each start. log must outlive this.
    TunerHost(MicrophoneFactory microphone, ILog& log);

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

    // ---- takes ----
    // None of these locks m_mutex, which can be held while a stream opens: the recorder has its own lock.

    /// False if the file could not be created, or no input was ever prepared. Blocks on the disk.
    bool startTake(const std::filesystem::path& path, double maxSeconds);
    /// Blocks until everything is in the file.
    TakeOutcome finishTake();
    /// Sound kept so far, rounded up; -1 if there is no take, or it ended by itself.
    [[nodiscard]] long long takeElapsedMs() const noexcept;
    /// Largest |sample| since the last call (one reader thread).
    float takePeak() noexcept { return m_recorder.takePeak(); }
    /// Length of a WAV file, rounded up so that a file with sound is never 0; -1 if it cannot be read.
    [[nodiscard]] static long long wavDurationMs(const std::filesystem::path& path, ILog& log);

private:
    const MicrophoneFactory m_microphone;
    ILog& m_log;
    std::mutex m_mutex;  // JNI calls can come from different threads
    engine::TakeRecorder m_recorder;  // before m_service, which feeds it: destroyed after it
    engine::TunerService m_service{&m_recorder};
    std::atomic<int> m_startCount{0};
};

}  // namespace muffledduck::bridge
