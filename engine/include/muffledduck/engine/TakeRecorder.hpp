#pragma once

#include "muffledduck/audio/IAudioSink.hpp"
#include "muffledduck/engine/SpscRingBuffer.hpp"

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <memory>
#include <mutex>
#include <span>
#include <thread>
#include <vector>

namespace muffledduck::io {
class WavAppender;  // muffledduck::io is a private dependency of the engine
}

namespace muffledduck::engine {

/// Why a take ended. The app only needs "Stopped or not"; the rest is for the log and the tests.
enum class TakeEnd { None, Stopped, InputChanged, NoInput, TimeLimit, WriteFailed };

struct TakeLimits {  // parameters, so that tests reach them in milliseconds
    double maxSeconds = 1800.0;
    double inputTimeoutSeconds = 2.0;
};

struct TakeResult {
    TakeEnd end = TakeEnd::None;  ///< None: there was no take.
    std::uint64_t numFrames = 0;  ///< In the file.
};

/// Keeps the peak level of the input and, during a take, writes the sound to a mono 24-bit WAV file.
///
///   audio thread    onAudio(): peak, and a copy into a lock-free ring while a take is active. Nothing else.
///   writer thread   exists only during a take; every kWritePeriod it empties the ring into the file.
///   control thread  start(), finish().
class TakeRecorder final : public audio::IAudioSink {
public:
    static constexpr std::size_t kRingCapacity = std::size_t{1} << 18;  // 5.5 s at 48 kHz
    static constexpr std::chrono::milliseconds kWritePeriod{500};

    TakeRecorder();
    ~TakeRecorder() override;  ///< Finishes an active take.

    TakeRecorder(const TakeRecorder&) = delete;
    TakeRecorder& operator=(const TakeRecorder&) = delete;

    // ---- IAudioSink ----
    void prepare(double sampleRate) override;                     ///< During a take: ends it, InputChanged.
    void onAudio(std::span<const float> mono) noexcept override;  ///< Audio thread.

    // ---- control thread (may block on the disk) ----
    /// Creates the file and starts the writer thread. False if the file could not be created, no input
    /// was prepared, or the previous take was not collected with finish().
    bool start(const std::filesystem::path& path, const TakeLimits& limits = {});
    /// Stops if still active, writes what is left, joins the thread. If that last write fails, end is WriteFailed.
    TakeResult finish();

    // ---- any thread, never blocks ----
    /// Sound is being kept. False before start(), and as soon as the take ends for any reason.
    [[nodiscard]] bool isActive() const noexcept;
    /// Length of the current or last take, counting what still waits in the ring.
    [[nodiscard]] double seconds() const noexcept;
    /// Largest |sample| since the last call (one reader thread). Works between takes too.
    float takePeak() noexcept;

private:
    /// Ends an active take. The first reason wins.
    void end(TakeEnd reason) noexcept;
    void keep(std::span<const float> mono) noexcept;
    void runWriter(std::chrono::duration<double> inputTimeout);
    void writeRing();

    std::atomic<float> m_peak{0.0f};
    /// None while a take is active. Its value before the first take only means "not active".
    std::atomic<TakeEnd> m_end{TakeEnd::Stopped};
    /// The audio thread is between its check of m_end and the end of its copy. finish() waits for it.
    std::atomic<bool> m_keeping{false};
    std::atomic<std::uint64_t> m_frames{0};  ///< Of the current or last take, the ring included.
    std::atomic<double> m_takeSampleRate{0.0};
    std::uint64_t m_maxFrames = 0;  ///< Set by start() while the audio thread is not keeping.
    SpscRingBuffer<float> m_ring{kRingCapacity};

    std::mutex m_mutex;              ///< start(), finish() and prepare(). Never taken by the audio or writer threads.
    double m_inputSampleRate = 0.0;  ///< 0: not prepared.
    std::filesystem::path m_path;
    std::unique_ptr<io::WavAppender> m_appender;  ///< Not null from start() to finish(). The writer's meanwhile.
    std::vector<float> m_writeBuffer;             ///< The writer's during a take.
    bool m_writeFailed = false;                   ///< The writer's during a take.

    std::mutex m_wakeMutex;
    std::condition_variable m_wake;
    bool m_finishRequested = false;  ///< Under m_wakeMutex.
    std::thread m_writer;
};

}  // namespace muffledduck::engine
