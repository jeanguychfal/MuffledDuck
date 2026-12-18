#include "muffledduck/plugins/Gain.hpp"

#include "muffledduck/core/Decibels.hpp"

#include <algorithm>

namespace muffledduck::plugins {

Gain::Gain(float gainDb) noexcept : gainDb_(std::clamp(gainDb, kMinDb, kMaxDb)) {
    smoother_.setCurrentAndTarget(targetGain());
}

void Gain::setGainDb(float db) noexcept {
    gainDb_.store(std::clamp(db, kMinDb, kMaxDb), std::memory_order_relaxed);
}

float Gain::targetGain() const noexcept {
    const float db = gainDb();
    return db <= kMinDb ? 0.0f : core::dbToGain(db);
}

void Gain::prepare(const core::ProcessSpec& spec) {
    smoother_.prepare(spec.sampleRate, kRampSeconds);
    reset();
}

void Gain::reset() noexcept {
    smoother_.setCurrentAndTarget(targetGain());
}

void Gain::process(core::AudioBufferView buffer) noexcept {
    smoother_.setTarget(targetGain());

    // Every channel gets the same gain curve, so compute it frame by frame.
    for (std::size_t frame = 0; frame < buffer.numFrames(); ++frame) {
        const float gain = smoother_.next();
        for (std::size_t ch = 0; ch < buffer.numChannels(); ++ch) {
            buffer.channel(ch)[frame] *= gain;
        }
    }
}

}  // namespace muffledduck::plugins
