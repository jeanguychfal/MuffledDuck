#include "muffledduck/audio/ThreadedSource.hpp"

#include <chrono>

namespace muffledduck::audio {

ThreadedSource::~ThreadedSource() {
    // Subclasses must call stop() in their own destructor (renderBlock is theirs); this is a safety net.
    stop();
}

bool ThreadedSource::start(IAudioSink& sink) {
    stop();
    rewind();
    m_block.assign(kBlockSize, 0.0f);
    sink.prepare(m_sampleRate);
    m_running = true;
    m_thread = std::thread([this, &sink] { run(sink); });
    return true;
}

void ThreadedSource::stop() {
    m_running = false;
    if (m_thread.joinable()) {
        m_thread.join();
    }
}

void ThreadedSource::run(IAudioSink& sink) {
    using Clock = std::chrono::steady_clock;
    const std::chrono::duration<double> blockDuration(static_cast<double>(kBlockSize) / m_sampleRate);
    Clock::time_point next = Clock::now();
    while (m_running.load()) {
        if (!renderBlock(m_block)) {
            break;
        }
        sink.onAudio(m_block);
        next += std::chrono::duration_cast<Clock::duration>(blockDuration);
        std::this_thread::sleep_until(next);
    }
    m_running = false;
}

}  // namespace muffledduck::audio
