#pragma once

#include "muffledduck/audio/IAudioSource.hpp"

#include <atomic>
#include <cstddef>
#include <span>
#include <thread>
#include <vector>

namespace muffledduck::audio {

/// Base for sources that compute their audio (synthetic signal, file playback): a thread renders
/// blocks and hands them to the sink at real-time pace, like a sound card would.
/// Subclasses implement renderBlock() (Template Method).
class ThreadedSource : public IAudioSource {
public:
    static constexpr std::size_t kBlockSize = 256;

    explicit ThreadedSource(double sampleRate) noexcept : m_sampleRate(sampleRate) {}
    ~ThreadedSource() override;

    ThreadedSource(const ThreadedSource&) = delete;
    ThreadedSource& operator=(const ThreadedSource&) = delete;

    bool start(IAudioSink& sink) override;
    void stop() override;
    [[nodiscard]] bool isRunning() const noexcept override { return m_running.load(); }
    [[nodiscard]] double sampleRate() const noexcept override { return m_sampleRate; }

protected:
    /// Fills the block. Return false to end the stream (end of file).
    virtual bool renderBlock(std::span<float> block) noexcept = 0;
    /// Called on the starting thread before the audio thread starts.
    virtual void rewind() noexcept {}
    /// For subclasses that learn their rate after construction (call before start()).
    void setSampleRate(double sampleRate) noexcept { m_sampleRate = sampleRate; }

private:
    void run(IAudioSink& sink);

    double m_sampleRate;
    std::atomic<bool> m_running{false};
    std::thread m_thread;
    std::vector<float> m_block;
};

}  // namespace muffledduck::audio
