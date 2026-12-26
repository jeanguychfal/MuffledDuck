#include "muffledduck/bridge/SplicePlanner.hpp"

#include "muffledduck/bridge/TrackSound.hpp"

#include <new>
#include <stdexcept>
#include <utility>

namespace muffledduck::bridge {

SplicePlanner::SplicePlanner(MixWriter::Sound sound) : m_sound(std::move(sound)) {
    if (m_sound.sampleRate < kMinSampleRate || m_sound.sampleRate > kMaxSampleRate) {
        throw std::invalid_argument("a sample rate from 8000 to 192000 Hz");
    }
    if (m_sound.tempo < tempo::kSlowest || m_sound.tempo > tempo::kFastest) {
        throw std::invalid_argument("the tempo must be 70 to 150%");
    }
}

bool SplicePlanner::step() {
    if (m_failure) {
        std::rethrow_exception(m_failure);
    }
    if (m_done) {
        return true;
    }
    try {
        if (!m_source) {
            m_source = MixWriter::atTempo(MixWriter::editedFile(m_sound, 0), m_sound);
        }
        try {
            m_done = m_source->plan(m_source->numFrames());
        } catch (const std::bad_alloc&) {
            throw;
        } catch (const std::exception& error) {
            throw mix::SoundReadError(0, error.what());
        }
    } catch (...) {
        m_failure = std::current_exception();
        close();
        throw;
    }
    if (m_done) {
        close();
    }
    return m_done;
}

const tempo::SplicePlan& SplicePlanner::splices() const noexcept {
    return m_source ? m_source->splices() : m_sound.splices;
}

void SplicePlanner::close() noexcept {
    if (m_source) {
        try {
            m_sound.splices = m_source->splices();
        } catch (const std::bad_alloc&) {
            m_sound.splices = {};
        }
        m_source.reset();
    }
}

}  // namespace muffledduck::bridge
