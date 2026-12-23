#include "muffledduck/bridge/ClipRenderer.hpp"

#include <algorithm>
#include <cmath>
#include <stdexcept>
#include <utility>

namespace muffledduck::bridge {

static_assert(std::atomic<std::size_t>::is_always_lock_free);
static_assert(std::atomic<bool>::is_always_lock_free);

ClipRenderer::ClipRenderer(io::WavData clip) : m_clip(std::move(clip)) {
    if (m_clip.buffer.numChannels() > 2) {
        throw std::invalid_argument("more than 2 channels");
    }
    if (m_clip.buffer.numChannels() == 0 || m_clip.buffer.numFrames() == 0) {
        throw std::invalid_argument("no sound");
    }
    if (!(m_clip.sampleRate >= kMinSampleRate && m_clip.sampleRate <= kMaxSampleRate)) {
        throw std::invalid_argument("unsupported sample rate");
    }
}

void ClipRenderer::seek(double seconds) noexcept {
    const double frame = seconds * m_clip.sampleRate;
    const std::size_t numFrames = m_clip.buffer.numFrames();
    std::size_t position = 0;
    if (frame >= static_cast<double>(numFrames)) {
        position = numFrames;
    } else if (frame > 0.0) {  // false for NaN too
        position = static_cast<std::size_t>(std::llround(frame));
    }
    // Seeking away from the end does not start the clip again. Done here, on the caller's side, so that render()
    // never writes m_playing: it could undo a setPlaying(true) that came right after a seek.
    if (ended()) {
        m_playing.store(false);
    }
    m_position.store(position);
}

double ClipRenderer::positionSeconds() const noexcept {
    return static_cast<double>(m_position.load()) / m_clip.sampleRate;
}

double ClipRenderer::durationSeconds() const noexcept {
    return static_cast<double>(m_clip.buffer.numFrames()) / m_clip.sampleRate;
}

void ClipRenderer::prepare(double /*sampleRate*/, std::size_t /*maxFrames*/) {
    // Nothing to size: the sound is copied as it is, one frame of the clip for one frame of the output.
}

void ClipRenderer::render(std::span<float> stereo) noexcept {
    std::fill(stereo.begin(), stereo.end(), 0.0f);
    if (!m_playing.load()) {
        return;
    }
    const std::size_t numFrames = m_clip.buffer.numFrames();
    std::size_t position = m_position.load();
    const std::size_t frames = std::min(stereo.size() / 2, numFrames - position);
    const std::span<const float> left = std::as_const(m_clip.buffer).channel(0);
    const std::span<const float> right = std::as_const(m_clip.buffer).channel(m_clip.buffer.numChannels() - 1);
    for (std::size_t frame = 0; frame < frames; ++frame) {
        stereo[2 * frame] = left[position + frame];
        stereo[2 * frame + 1] = right[position + frame];
    }
    // Not stored if seek() moved the position meanwhile: the seek wins. At the end nothing is left to play.
    m_position.compare_exchange_strong(position, position + frames);
}

}  // namespace muffledduck::bridge
