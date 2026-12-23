#pragma once

#include "muffledduck/audio/IAudioRenderer.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <span>

namespace muffledduck::bridge {

/// Plays samples held in memory, mono (to both sides) or stereo, at the file's own rate: the output must be
/// given clip.sampleRate, and converts to the device's. Silent unless playing. At the end it stops playing.
class ClipRenderer final : public audio::IAudioRenderer {
public:
    static constexpr double kMinSampleRate = 8000.0;
    static constexpr double kMaxSampleRate = 192000.0;

    /// Throws std::invalid_argument for more than 2 channels, no sound, or a rate outside the limits.
    explicit ClipRenderer(io::WavData clip);

    // ---- any thread ----
    void setPlaying(bool playing) noexcept { m_playing.store(playing); }
    void seek(double seconds) noexcept;  ///< Held within the clip.
    [[nodiscard]] double positionSeconds() const noexcept;
    [[nodiscard]] double durationSeconds() const noexcept;
    [[nodiscard]] bool ended() const noexcept { return m_position.load() == m_clip.buffer.numFrames(); }

    void prepare(double sampleRate, std::size_t maxFrames) override;
    void render(std::span<float> stereo) noexcept override;

private:
    io::WavData m_clip;  ///< Not changed once built: every thread reads it.
    std::atomic<std::size_t> m_position{0};  ///< Frames already played.
    std::atomic<bool> m_playing{false};
};

}  // namespace muffledduck::bridge
