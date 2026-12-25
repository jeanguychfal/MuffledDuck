#pragma once

#include "PitchPath.hpp"

#include "muffledduck/core/ISampleSource.hpp"

#include <cstddef>
#include <cstdint>
#include <span>
#include <vector>

namespace muffledduck::tune {

/// A run of frames that have a period.
struct FrameRun {
    std::size_t first = 0;
    std::size_t end = 0;  ///< Without it.
};

/// The marks [firstMark, endMark) of one phrase: between two phrases there is no mark.
struct Phrase {
    std::uint32_t firstMark = 0;
    std::uint32_t endMark = 0;  ///< Without it.
};

/// One mark for each period, always at the same point of the wave, and its pitch (ADR 0013, steps 3 and 4).
struct PeriodMarks {
    std::vector<double> marks;   ///< In frames of the recording, increasing.
    std::vector<float> pitches;  ///< One for each mark, as Note::midi.
    std::vector<Phrase> phrases;
};

/// The runs to mark, in order: 50 ms or more, and ended after 10 s.
[[nodiscard]] std::vector<FrameRun> findRuns(std::span<const PathFrame> frames);

/// Adds the marks and the phrases of one run, split at its attacks. Runs are given in order.
/// `frames` and `hop` are those of the PitchPath of `sound`, after its path was found. Not real-time.
void appendRunMarks(core::ISampleSource& sound, std::uint32_t sampleRate, std::uint32_t hop,
                    std::span<const PathFrame> frames, FrameRun run, PeriodMarks& result);

}  // namespace muffledduck::tune
