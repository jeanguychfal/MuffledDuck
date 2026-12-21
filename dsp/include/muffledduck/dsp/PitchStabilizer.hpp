#pragma once

#include "muffledduck/dsp/MedianFilter.hpp"
#include "muffledduck/dsp/NoteMath.hpp"
#include "muffledduck/dsp/YinPitchDetector.hpp"

#include <cstddef>

namespace muffledduck::dsp {

struct StabilizerSettings {
    /// Voiced frames combined by the median (5 frames at 50 per second = 100 ms).
    std::size_t medianLength = 5;
    /// Hysteresis: the displayed note only changes once the pitch is more than
    /// 50 + hysteresisCents away from it, so a note played right between two notes does not flicker.
    double hysteresisCents = 15.0;
    /// Unvoiced frames to wait before the reading goes blank (keeps the note during short gaps).
    /// AnalysisEngine sets it to 160 ms worth of frames at its reading rate.
    std::size_t holdFrames = 8;
    /// A jump larger than this (in cents) away from the median restarts the median at once,
    /// so a new note shows within one frame instead of waiting for the old values to age out.
    double restartJumpCents = 150.0;
};

struct StableReading {
    bool hasPitch = false;
    double frequencyHz = 0.0;  ///< Median-filtered frequency.
    int midi = 0;              ///< Displayed note.
    double cents = 0.0;        ///< Distance from the displayed note (can exceed +-50 because of hysteresis).
    float confidence = 0.0f;
};

/// Turns noisy per-frame pitch estimates into a reading that is pleasant to look at:
/// median filter, note hysteresis and a short hold. No allocation.
class PitchStabilizer {
public:
    PitchStabilizer() = default;
    explicit PitchStabilizer(const StabilizerSettings& settings) { configure(settings); }

    void configure(const StabilizerSettings& settings) noexcept;
    void setA4Hz(double a4Hz) noexcept { m_a4Hz = a4Hz; }
    [[nodiscard]] double a4Hz() const noexcept { return m_a4Hz; }

    [[nodiscard]] StableReading update(const PitchEstimate& estimate) noexcept;
    void reset() noexcept;

private:
    StabilizerSettings m_settings;
    MedianFilter m_median;
    double m_a4Hz = kDefaultA4Hz;
    StableReading m_last;
    std::size_t m_missedFrames = 0;
};

}  // namespace muffledduck::dsp
