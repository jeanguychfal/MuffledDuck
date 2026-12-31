#pragma once

#include "muffledduck/beat/Match.hpp"

#include <cstddef>
#include <cstdint>
#include <optional>
#include <span>
#include <vector>

namespace muffledduck::beat {

// Pure, any thread (ADR 0024).

/// How much later the sound goes at a place of it.
struct Bend {
    double time = 0;  ///< Seconds of the sound at 100%.
    double by = 0;    ///< Seconds at 100%.
};

/// A track put on the lines of a leader. A place `u` of its sound, seconds at 100%, is then heard at
/// `start + (u + by(u) - by of the first bend) * 10000 / tempo`: by(u) goes evenly from one bend to the next and stays
/// as it is before the first and after the last. So `start - by of the first bend * 10000 / tempo` is where the track
/// would be at one speed.
struct LineMatch {
    std::uint32_t tempo = 10000;
    double start = 0;             ///< On the time line, at 0 or later, the first bend included.
    std::vector<Bend> bends;      ///< In order, 1,000 at most; none or two and more. Empty: one speed.
    std::vector<double> leftOut;  ///< Times of the known beats that were left out, seconds of the sound, in order.
    double most = 0;              ///< Largest change of speed, 0.04 is 4%.
    std::size_t leaderGrid = 0;   ///< Those used, in Beats::grids.
    std::size_t trackGrid = 0;
    double count = 1;  ///< Beats of the leader for one of the track: a power of 2.
};

/// Puts the known beats of `track` on the lines of `leader`, with the gentlest stretch that brings each within 0.02 s.
/// The strongest grid of the leader that match chooses is its lines; a steady grid has a beat at each count.
/// `marks`: times of the beats of `track` that are marks, seconds of its sound, and `leaderMarks` those of the leader:
/// a mark is trusted, only found beats are judged, all together (ADR 0024, "Wrong beats"). `bend` false: one speed (a
/// repeated part, a count that is not sure). Empty: not sure. Throws std::invalid_argument: a tempo of 0, marks out of
/// order.
[[nodiscard]] std::optional<LineMatch> matchLines(const Placed& leader, const Placed& track,
                                                  std::span<const double> marks, bool bend,
                                                  std::span<const double> leaderMarks = {});

/// How a track is heard next to a leader.
struct Apart {
    double most = 0;          ///< Seconds: the largest distance of a known beat from its line.
    std::vector<double> far;  ///< Times of the known beats over 0.03 s from their line, seconds of the sound.
    std::size_t known = 0;    ///< Known beats that have a line.
    bool few = false;         ///< Some are far, but up to 1 in 10, never over 4 in a row: "mark near".
};

/// How the track is heard now. Empty: no beats in one of them.
[[nodiscard]] std::optional<Apart> apartFrom(const Placed& leader, const Placed& track,
                                             std::span<const double> leaderMarks = {});

}  // namespace muffledduck::beat
