#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/dsp/YinPitchDetector.hpp"

#include <array>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <span>
#include <vector>

namespace muffledduck::tune {

inline constexpr std::size_t kMaxCandidates = 4;

/// One frame every 10 ms.
struct PathFrame {
    float rms = 0.0f;
    float period = 0.0f;  ///< Of the path, in frames of the recording. 0: no note.
    /// The smallest normalized difference of the frame, as read. Infinity in a frame too quiet to be looked at.
    float lowest = std::numeric_limits<float>::infinity();
    std::uint8_t numCandidates = 0;
    std::array<float, kMaxCandidates> lag{};  ///< In frames of the recording.
    std::array<float, kMaxCandidates> cost{};
};

/// The sum of a[i] * b[i], added in 8 separate sums (ADR 0011).
[[nodiscard]] float dotProduct(const float* a, const float* b, std::size_t size) noexcept;

/// Fills PathFrame::period with the cheapest path through the candidates (ADR 0013, step 2).
void choosePath(std::span<PathFrame> frames);

/// Gives a period to a gap of 1 to 6 frames of "no note" whose frames all have `lowest` under 0.7, between periods
/// at most 2.5 times apart (end of step 2).
void fillShortGaps(std::span<PathFrame> frames) noexcept;

/// The periods a sound may have at each frame, then the best path through them (ADR 0013, steps 1 and 2).
/// Not real-time. One thread at a time.
class PitchPath {
public:
    /// `sound` outlives it. The rate is that of the sound, 8000 to 192000 Hz.
    PitchPath(core::ISampleSource& sound, std::uint32_t sampleRate);

    /// Finds the candidates of the next second of frames. True: every frame is done, and later calls do nothing.
    [[nodiscard]] bool readFrames();

    /// After readFrames() gave true: fills PathFrame::period, short gaps included.
    void findPath();

    [[nodiscard]] std::span<const PathFrame> frames() const noexcept { return m_frames; }
    [[nodiscard]] std::size_t framesDone() const noexcept { return m_framesDone; }

    /// Frames of the recording from one PathFrame to the next: frame k is at k * hop().
    [[nodiscard]] std::uint32_t hop() const noexcept { return m_hop * m_decimation; }

private:
    void readReduced(std::int64_t first, std::int64_t end);
    void findCandidates(std::span<const float> window, PathFrame& frame) noexcept;

    core::ISampleSource& m_sound;
    std::uint32_t m_sampleRate;
    std::uint32_t m_decimation;  ///< D: one sample kept out of D.
    std::uint32_t m_hop;         ///< H: reduced samples from one frame to the next.
    dsp::YinPitchDetector m_yin;
    std::vector<float> m_lowPass;
    std::vector<float> m_block;
    std::vector<float> m_reduced;
    std::vector<PathFrame> m_frames;
    std::size_t m_framesDone = 0;
};

}  // namespace muffledduck::tune
