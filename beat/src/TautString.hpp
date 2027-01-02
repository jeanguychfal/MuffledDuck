#pragma once

#include <cstddef>
#include <vector>

namespace muffledduck::beat {

// Pure. All seconds are as heard.

inline constexpr double kWithin = 0.02;  ///< Seconds: how near its line a known beat is brought.
inline constexpr double kSlowest = 0.7;  ///< Of the recording: no part of a track is heard outside these.
inline constexpr double kFastest = 1.5;

/// A beat: `at` is where it is heard at one speed, `by` how much later its line is.
struct Aim {
    double at = 0;
    double by = 0;
    double time = 0;  ///< Seconds of the sound.
    bool mark = false;
    double bump = 0;  ///< Of `by`: how far a mark of the leader is from where the beats beside it have it.
};

/// A place where the string bends: the beat that it is at, in the aims, and how much later it is heard there.
struct Knot {
    std::size_t beat = 0;
    double by = 0;
};

/// The tightest string through `by` +- `within` of each aim, flat before the first and after the last (ADR 0024). One
/// knot: all go later by the same. None: nothing moves.
[[nodiscard]] std::vector<Knot> stringOf(const std::vector<Aim>& aims, double within);

/// The change of time heard for each second of one speed, from knot i - 1 to knot i; 0 outside.
[[nodiscard]] double slopeOf(const std::vector<Aim>& aims, const std::vector<Knot>& knots, std::size_t i);

/// Whether a part of this slope is heard within 70 to 150% of the recording, at `speed`.
[[nodiscard]] bool inLimits(double speed, double slope);

}  // namespace muffledduck::beat
