#pragma once

#include "muffledduck/engine/Readings.hpp"
#include "muffledduck/profiles/InstrumentProfile.hpp"

#include <optional>
#include <span>
#include <vector>

namespace muffledduck::engine {

struct TimedReading {
    double timeSeconds = 0.0;  ///< End of the analysis frame.
    TunerReading reading;
};

/// Runs a recording through the same AnalysisEngine as the live tuner, as fast as possible.
[[nodiscard]] std::vector<TimedReading> analyzeRecording(std::span<const float> mono, double sampleRate,
                                                         profiles::InstrumentId instrument, double a4Hz);

/// One answer for a whole recording: the median frequency of the frames that had a pitch.
struct RecordingSummary {
    double frequencyHz = 0.0;
    int midi = 0;
    double cents = 0.0;
    std::size_t voicedFrames = 0;
    std::size_t totalFrames = 0;
};
[[nodiscard]] std::optional<RecordingSummary> summarize(const std::vector<TimedReading>& readings, double a4Hz);

}  // namespace muffledduck::engine
