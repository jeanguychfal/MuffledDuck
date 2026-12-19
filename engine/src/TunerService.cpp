#include "muffledduck/engine/TunerService.hpp"

namespace muffledduck::engine {

bool TunerService::start(std::unique_ptr<audio::IAudioSource> source) {
    stop();
    m_lastError.clear();
    if (!source) {
        m_lastError = "no audio source";
        return false;
    }
    if (!source->start(m_engine)) {
        m_lastError = source->lastError();
        if (m_lastError.empty()) {
            m_lastError = "the audio input could not start";
        }
        return false;
    }
    m_source = std::move(source);
    m_engine.startThread();
    return true;
}

void TunerService::stop() {
    if (m_source) {
        m_source->stop();  // first: no more onAudio() calls
        m_source.reset();
    }
    m_engine.stopThread();
}

}  // namespace muffledduck::engine
