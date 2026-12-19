#include "muffledduck/plugins/Gain.hpp"

#include "muffledduck/core/Decibels.hpp"

#include <algorithm>

namespace muffledduck::plugins {

Gain::Gain(float gainDb) noexcept : m_gainDb(std::clamp(gainDb, kMinDb, kMaxDb)) {
    m_smoother.setCurrentAndTarget(targetGain());
}

void Gain::setGainDb(float db) noexcept {
    m_gainDb.store(std::clamp(db, kMinDb, kMaxDb), std::memory_order_relaxed);
}

float Gain::targetGain() const noexcept {
    const float db = gainDb();
    return db <= kMinDb ? 0.0f : core::dbToGain(db);
}

void Gain::prepare(const core::ProcessSpec& spec) {
    m_smoother.prepare(spec.sampleRate, kRampSeconds);
    reset();
}

void Gain::reset() noexcept {
    m_smoother.setCurrentAndTarget(targetGain());
}

void Gain::process(core::AudioBufferView buffer) noexcept {
    m_smoother.setTarget(targetGain());

    // Every channel gets the same gain curve, so compute it frame by frame.
    for (std::size_t frame = 0; frame < buffer.numFrames(); ++frame) {
        const float gain = m_smoother.next();
        for (std::size_t ch = 0; ch < buffer.numChannels(); ++ch) {
            buffer.channel(ch)[frame] *= gain;
        }
    }
}

}  // namespace muffledduck::plugins
