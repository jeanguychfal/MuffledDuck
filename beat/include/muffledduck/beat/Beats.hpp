#pragma once

#include <span>
#include <vector>

namespace muffledduck::beat {

// Pure. Times are seconds of the sound of the rises.

struct Beat {
    double time = 0;
    double count = 0;  ///< Of periods since the first beat.
};

/// One way of counting the beats of a sound.
struct Grid {
    double first = 0;  ///< Time of count 0 on the line.
    double period = 0;
    float strength = 0;
    float between = 0;  ///< Strength halfway between beats, 1 is as on the beats.
    bool steady = false;
    std::vector<Beat> beats;  ///< The clear beats, in order.
};

struct Beats {
    std::vector<Grid> grids;  ///< The strongest first. Empty: no clear beat.
};

/// `rises` as Rises::values() gives them, or moved through the edits of a track.
[[nodiscard]] Beats findBeats(std::span<const float> rises);

/// Every line to draw, lost beats and halves included.
[[nodiscard]] std::vector<double> linesOf(const Grid& grid);

/// The BPM of those lines.
[[nodiscard]] double linesPerMinute(const Grid& grid) noexcept;

}  // namespace muffledduck::beat
