#pragma once

#include <cstdint>
#include <vector>

namespace muffledduck::tune {

struct Note {
    std::uint32_t firstMark = 0;
    std::uint32_t endMark = 0;  ///< Without it.
    double midi = 0.0;          ///< The pitch played, for A4 = 440 Hz.
    bool joined = false;        ///< Goes on from the note before, without a break.
};

/// The periods and the notes of a recording. Plain data.
struct PitchMap {
    std::uint32_t sampleRate = 0;
    std::uint64_t numFrames = 0;  ///< Of the recording.
    std::vector<double> marks;    ///< In frames, increasing.
    std::vector<float> pitches;   ///< One for each mark, as Note::midi.
    std::vector<Note> notes;      ///< In order. Each mark is in exactly one.
    double clearSeconds = 0.0;
    double soundSeconds = 0.0;
};

}  // namespace muffledduck::tune
