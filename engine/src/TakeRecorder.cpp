#include "muffledduck/engine/TakeRecorder.hpp"

#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <algorithm>
#include <cmath>
#include <exception>
#include <system_error>

namespace muffledduck::engine {

static_assert(std::atomic<float>::is_always_lock_free);
static_assert(std::atomic<TakeEnd>::is_always_lock_free);
static_assert(std::atomic<std::uint64_t>::is_always_lock_free);

TakeRecorder::TakeRecorder() : m_writeBuffer(kRingCapacity) {}

TakeRecorder::~TakeRecorder() { finish(); }

void TakeRecorder::prepare(double sampleRate) {
    std::lock_guard lock(m_mutex);
    m_inputSampleRate = sampleRate;
    end(TakeEnd::InputChanged);
}

void TakeRecorder::onAudio(std::span<const float> mono) noexcept {
    float blockPeak = 0.0f;
    for (const float sample : mono) {
        blockPeak = std::max(blockPeak, std::abs(sample));
    }
    float peak = m_peak.load(std::memory_order_relaxed);
    while (peak < blockPeak && !m_peak.compare_exchange_weak(peak, blockPeak, std::memory_order_relaxed)) {
    }

    if (!isActive()) {
        return;
    }
    // Checked again once m_keeping is up: finish() either sees the flag, or this thread sees the end.
    m_keeping.store(true);
    if (isActive()) {
        keep(mono);
    }
    m_keeping.store(false);
}

void TakeRecorder::keep(std::span<const float> mono) noexcept {
    const std::uint64_t frames = m_frames.load(std::memory_order_relaxed);
    const std::uint64_t room = m_maxFrames - frames;
    const std::span<const float> wanted =
        mono.first(static_cast<std::size_t>(std::min<std::uint64_t>(mono.size(), room)));
    const std::size_t written = m_ring.push(wanted);
    m_frames.store(frames + written, std::memory_order_relaxed);
    if (written < wanted.size()) {
        end(TakeEnd::WriteFailed);  // the writer fell behind: nothing may be kept after the gap
    } else if (frames + written == m_maxFrames) {
        end(TakeEnd::TimeLimit);
    }
}

void TakeRecorder::end(TakeEnd reason) noexcept {
    TakeEnd expected = TakeEnd::None;
    m_end.compare_exchange_strong(expected, reason);
}

bool TakeRecorder::start(const std::filesystem::path& path, const TakeLimits& limits) {
    std::lock_guard lock(m_mutex);
    if (m_appender || m_inputSampleRate <= 0.0) {
        return false;
    }
    std::error_code error;
    const bool existed = std::filesystem::exists(path, error);
    try {
        m_path = path;
        m_appender =
            std::make_unique<io::WavAppender>(path, static_cast<std::uint32_t>(std::lround(m_inputSampleRate)));
        while (m_ring.pop(m_writeBuffer) != 0) {  // not clear(): the audio thread may be running
        }
        m_frames.store(0);
        m_takeSampleRate.store(m_inputSampleRate);
        m_maxFrames = static_cast<std::uint64_t>(std::llround(std::max(0.0, limits.maxSeconds) * m_inputSampleRate));
        m_writeFailed = false;
        m_finishRequested = false;  // no writer thread yet
        const std::chrono::duration<double> inputTimeout(limits.inputTimeoutSeconds);
        m_writer = std::thread([this, inputTimeout] { runWriter(inputTimeout); });
    } catch (const std::exception&) {
        m_appender.reset();
        // The appender can fail after it created the file. A file that was there before is left alone.
        if (!existed) {
            std::filesystem::remove(path, error);
        }
        return false;
    }
    m_end.store(TakeEnd::None);
    return true;
}

TakeResult TakeRecorder::finish() {
    std::lock_guard lock(m_mutex);
    if (!m_appender) {
        return {};
    }
    end(TakeEnd::Stopped);
    // A block being copied belongs to this take: wait for it (microseconds), so that the last write has it.
    while (m_keeping.load()) {
        std::this_thread::yield();
    }
    {
        std::lock_guard wakeLock(m_wakeMutex);
        m_finishRequested = true;
    }
    m_wake.notify_one();
    m_writer.join();

    TakeResult result{m_end.load(), m_appender->numFrames()};
    m_appender.reset();
    if (m_writeFailed) {
        // A sync that failed leaves the header counting frames that the appender does not: ask the file.
        try {
            result.numFrames =
                static_cast<std::uint64_t>(std::llround(io::readWavDuration(m_path) * m_takeSampleRate.load()));
        } catch (const std::exception&) {
            // The file cannot be read: keep the count of the appends that succeeded.
        }
    }
    m_frames.store(result.numFrames);
    return result;
}

void TakeRecorder::runWriter(std::chrono::duration<double> inputTimeout) {
    using Clock = std::chrono::steady_clock;
    Clock::time_point lastSound = Clock::now();
    std::uint64_t framesSeen = 0;
    bool finishing = false;
    while (!finishing) {
        {
            std::unique_lock lock(m_wakeMutex);
            finishing = m_wake.wait_for(lock, kWritePeriod, [this] { return m_finishRequested; });
        }
        const std::uint64_t frames = m_frames.load(std::memory_order_relaxed);
        const Clock::time_point now = Clock::now();
        if (frames != framesSeen) {
            framesSeen = frames;
            lastSound = now;
        } else if (now - lastSound >= inputTimeout) {
            end(TakeEnd::NoInput);
        }
        writeRing();
    }
}

void TakeRecorder::writeRing() {
    const std::size_t count = m_ring.pop(m_writeBuffer);
    if (count == 0 || m_writeFailed) {
        return;
    }
    try {
        m_appender->append(std::span<const float>(m_writeBuffer).first(count));
    } catch (const std::exception&) {  // WavError, or no memory for the append
        m_writeFailed = true;
        m_end.store(TakeEnd::WriteFailed);  // whatever ended the take, the file is missing sound
    }
}

bool TakeRecorder::isActive() const noexcept { return m_end.load() == TakeEnd::None; }

double TakeRecorder::seconds() const noexcept {
    const double sampleRate = m_takeSampleRate.load();
    return sampleRate > 0.0 ? static_cast<double>(m_frames.load()) / sampleRate : 0.0;
}

float TakeRecorder::takePeak() noexcept { return m_peak.exchange(0.0f, std::memory_order_relaxed); }

}  // namespace muffledduck::engine
