#pragma once

#include "muffledduck/audio/IAudioSource.hpp"
#include "muffledduck/audio/SplitSink.hpp"
#include "muffledduck/engine/AnalysisEngine.hpp"

#include <memory>
#include <string>

namespace muffledduck::engine {

/// Owns one AnalysisEngine and the audio source currently feeding it, and starts/stops both
/// together. Front ends (CLI, desktop GUI, Android) use this instead of wiring threads themselves.
class TunerService {
public:
    /// tap: an optional second receiver of the same audio. Not owned; must outlive the service.
    explicit TunerService(audio::IAudioSink* tap = nullptr) : m_sink(m_engine, tap) {}
    ~TunerService() { stop(); }

    TunerService(const TunerService&) = delete;
    TunerService& operator=(const TunerService&) = delete;

    /// Stops any previous source, then starts this one and the analysis thread.
    /// Returns false (and keeps nothing running) if the source could not start.
    bool start(std::unique_ptr<audio::IAudioSource> source);
    void stop();

    [[nodiscard]] bool isRunning() const noexcept { return m_source != nullptr && m_source->isRunning(); }
    [[nodiscard]] AnalysisEngine& engine() noexcept { return m_engine; }
    [[nodiscard]] audio::IAudioSource* source() noexcept { return m_source.get(); }
    /// Why the last start() failed.
    [[nodiscard]] const std::string& lastError() const noexcept { return m_lastError; }

private:
    AnalysisEngine m_engine;
    audio::SplitSink m_sink;  ///< What the source feeds: the engine, then the tap.
    std::unique_ptr<audio::IAudioSource> m_source;
    std::string m_lastError;
};

}  // namespace muffledduck::engine
