#include "muffledduck/beat/Lines.hpp"

#include "KnownBeats.hpp"
#include "LeastSquares.hpp"
#include "MatchFrom.hpp"
#include "ReferenceBeats.hpp"
#include "TautString.hpp"
#include "WrongBeats.hpp"

#include <algorithm>
#include <cmath>
#include <iterator>
#include <limits>
#include <stdexcept>
#include <utility>

namespace muffledduck::beat {
namespace {

constexpr double kPlayedToo = 0.03;  ///< Seconds: a beat of the leader left out that the track has too.
constexpr double kWider = 0.005;     ///< Added to it until the bends fit.
constexpr std::size_t kMostBends = 1000;
constexpr double kLeaderMark = 0.05;     ///< Seconds: a beat of the leader that is a mark.
constexpr double kFar = 0.03;            ///< Seconds: apartFrom.
constexpr std::size_t kFewOf = 10;       ///< "mark near": 1 in 10 at most,
constexpr std::size_t kLongestRun = 4;   ///< never over 4 in a row.
constexpr double kSamePlace = 0.005;     ///< Seconds.
constexpr double kShortestStart = 0.05;  ///< Seconds of sound: a shorter one is not stretched on its own.
constexpr double kWhole = 1e-6;          ///< Of a beat.
constexpr double kSameBeat = 0.001;      ///< Seconds: a beat that is a mark.

[[nodiscard]] bool isMark(std::span<const double> marks, double time, double within) {
    return std::any_of(marks.begin(), marks.end(),
                       [time, within](double each) { return std::fabs(each - time) < within; });
}

/// The lines of the leader: its known beats without its own wrong ones, by the same rule against its average line. Its
/// marks stay. Empty: no beats, or too many of them wrong.
[[nodiscard]] std::optional<Grid> linesOfLeader(const Grid& grid, double speed, std::span<const double> marks) {
    if (!(grid.period > 0.0)) {
        return std::nullopt;
    }
    Grid lines = grid;
    lines.steady = false;
    lines.beats = knownBeatsOf(grid);
    if (lines.beats.empty()) {
        return std::nullopt;
    }
    std::vector<double> counts;
    std::vector<double> times;
    for (const Beat& beat : lines.beats) {
        counts.push_back(beat.count);
        times.push_back(beat.time);
    }
    const std::optional<Line> average = fitLine(counts, times, std::vector<double>(times.size(), 1.0));
    if (!average.has_value()) {
        return lines;
    }
    // Even by count, so that between two beats means between their counts.
    std::vector<Aim> aims;
    for (const Beat& beat : lines.beats) {
        const double line = average->at0 + average->slope * beat.count;
        aims.push_back({line / speed, (beat.time - line) / speed, beat.time, isMark(marks, beat.time, kLeaderMark)});
    }
    std::vector<double> leftOut;
    // Its speed is its own: no part of it is out of the limits.
    if (!dropWrong(aims, 1.0, leftOut)) {
        return std::nullopt;
    }
    std::erase_if(lines.beats, [&leftOut](const Beat& beat) {
        return std::binary_search(leftOut.begin(), leftOut.end(), beat.time);
    });
    return lines;
}

[[nodiscard]] bool isWhole(double value) { return std::fabs(value - std::round(value)) < kWhole; }

/// A beat of the track and the beat of the leader that it goes with.
struct Played {
    double at = 0;          ///< Seconds, where the track is heard at one speed.
    double by = 0;          ///< How much later the beat of the leader is, as found.
    bool kept = true;       ///< The beat of the leader is in its lines.
    std::size_t found = 0;  ///< Where it is in the beats of the leader.
};

/// The beats of the track, in order, that have a beat of the leader as found, whether it is in the lines or not.
[[nodiscard]] std::vector<Played> playedBy(const std::vector<Beat>& leader, const Grid& lines, const Placed& placed,
                                           const std::vector<Beat>& track, const Matched& matched) {
    const double slope = kAsRecorded / placed.tempo;
    std::vector<Played> played;
    std::size_t theirs = 0;
    std::size_t line = 0;
    for (const Beat& beat : track) {
        const double count = matched.shift + beat.count * matched.count;
        while (theirs < leader.size() && leader[theirs].count < count - kWhole) {
            ++theirs;
        }
        if (theirs == leader.size() || std::fabs(leader[theirs].count - count) >= kWhole) {
            continue;
        }
        while (line < lines.beats.size() && lines.beats[line].count < count - kWhole) {
            ++line;
        }
        const bool kept = line < lines.beats.size() && lines.beats[line].count < count + kWhole;
        const double at = matched.start + beat.time * kAsRecorded / matched.tempo;
        played.push_back({at, placed.start + leader[theirs].time * slope - at, kept, theirs});
    }
    return played;
}

/// Step 6 of "Wrong beats": a beat of the leader that was left out and that the track plays too is real. It comes back
/// into `lines` where the pair is near the line between the pairs beside it whose beat of the leader was kept.
void bringBack(Grid& lines, const Placed& leader, const Grid& grid, const std::vector<Beat>& track,
               const Matched& matched) {
    const std::vector<Beat> found = knownBeatsOf(grid);
    const std::vector<Played> played = playedBy(found, lines, leader, track, matched);
    std::vector<Beat> back;
    const Played* before = nullptr;
    std::size_t after = 0;  // The first kept pair past the one looked at.
    for (std::size_t i = 0; i < played.size(); ++i) {
        const Played& pair = played[i];
        if (pair.kept) {
            before = &pair;
            continue;
        }
        after = std::max(after, i + 1);
        while (after < played.size() && !played[after].kept) {
            ++after;
        }
        const Played* next = after < played.size() ? &played[after] : nullptr;
        if (before == nullptr && next == nullptr) {
            continue;
        }
        double there = before != nullptr ? before->by : next->by;
        if (before != nullptr && next != nullptr) {
            there += (pair.at - before->at) / (next->at - before->at) * (next->by - before->by);
        }
        if (std::fabs(pair.by - there) <= kPlayedToo) {
            back.push_back(found[pair.found]);
        }
    }
    const std::size_t kept = lines.beats.size();
    lines.beats.insert(lines.beats.end(), back.begin(), back.end());
    std::inplace_merge(lines.beats.begin(), lines.beats.begin() + static_cast<std::ptrdiff_t>(kept), lines.beats.end(),
                       [](const Beat& a, const Beat& b) { return a.count < b.count; });
}

/// What a match along the lines knows of the two.
struct Pairing {
    const ReferenceBeats& leader;
    std::vector<double> leaderMarks;  ///< The counts of the lines of the leader that are marks of it.
    std::vector<Beat> beats;          ///< Of the track.
    std::span<const double> marks;
    double count = 1;
    double speed = 1;
};

/// The beats that have a line, for the track at `start` with its count 0 at `shift` of the leader.
[[nodiscard]] std::vector<Aim> aimsOf(const Pairing& pairing, double shift, double start) {
    std::vector<Aim> aims;
    for (const Beat& beat : pairing.beats) {
        const double place = shift + beat.count * pairing.count;
        if (!isWhole(place)) {
            continue;  // Between two lines: it moves with its neighbors.
        }
        const double at = start + beat.time / pairing.speed;
        const double line = pairing.leader.timeOf(place);
        double bump = 0.0;
        if (isMark(pairing.leaderMarks, place, kWhole)) {
            bump = line - 0.5 * (pairing.leader.timeOf(place - 1.0) + pairing.leader.timeOf(place + 1.0));
        }
        aims.push_back({at, line - at, beat.time, isMark(pairing.marks, beat.time, kSameBeat), bump});
    }
    return aims;
}

/// The match at this place. Empty, with `early` set: it would start before 0:00. Empty otherwise: not sure.
[[nodiscard]] std::optional<LineMatch> bendAt(std::vector<Aim> aims, double speed, double start, bool bend,
                                              bool& early) {
    early = false;
    LineMatch match;
    std::vector<Knot> knots;
    if (bend) {
        if (aims.empty() || !dropWrong(aims, speed, match.leftOut) || aims.empty()) {
            return std::nullopt;
        }
        double within = kWithin;
        knots = stringOf(aims, within);
        // Two places are kept for the start.
        while (knots.size() > kMostBends - 2) {
            within += kWider;
            knots = stringOf(aims, within);
        }
    }
    const double constant = knots.empty() ? 0.0 : knots.front().by;
    double from = start + constant;
    if (from < -kSamePlace) {
        // The sound before the first beat is shortened, within 150%.
        const double first = aims.empty() ? 0.0 : aims.front().time;
        const double heard = aims.empty() ? 0.0 : aims.front().at + constant;
        if (!bend || first < kShortestStart || !(heard > 0.0) || first / heard > kFastest) {
            early = true;
            return std::nullopt;
        }
        match.bends.push_back({0.0, -start * speed});
        match.bends.push_back({first, constant * speed});
        for (const Knot& knot : knots) {
            if (aims[knot.beat].time > first) {
                match.bends.push_back({aims[knot.beat].time, knot.by * speed});
            }
        }
        from = 0.0;
    } else if (knots.size() > 1) {
        for (const Knot& knot : knots) {
            match.bends.push_back({aims[knot.beat].time, knot.by * speed});
        }
    }
    match.start = std::max(0.0, from);
    for (std::size_t i = 1; i < match.bends.size(); ++i) {
        const double sound = match.bends[i].time - match.bends[i - 1].time;
        const double slope = (match.bends[i].by - match.bends[i - 1].by) / sound;
        if (!inLimits(speed, slope)) {
            return std::nullopt;
        }
        match.most = std::max(match.most, std::fabs(1.0 / (1.0 + slope) - 1.0));
    }
    return match;
}

}  // namespace

std::optional<LineMatch> matchLines(const Placed& leader, const Placed& track, std::span<const double> marks, bool bend,
                                    std::span<const double> leaderMarks) {
    if (leader.tempo == 0 || track.tempo == 0) {
        throw std::invalid_argument("a tempo of 0");
    }
    for (std::size_t i = 0; i < marks.size(); ++i) {
        if (!std::isfinite(marks[i]) || (i > 0 && marks[i] <= marks[i - 1])) {
            throw std::invalid_argument("marks out of order");
        }
    }
    const std::optional<double> firstMark = marks.empty() ? std::nullopt : std::optional<double>(marks.front());
    const std::optional<Matched> matched = matchFrom(leader, track, firstMark, true);
    if (!matched.has_value()) {
        return std::nullopt;
    }
    std::optional<Grid> lines =
        linesOfLeader(leader.beats.grids[matched->referenceGrid], leader.tempo / kAsRecorded, leaderMarks);
    if (!lines.has_value()) {
        return std::nullopt;
    }
    const std::vector<Beat> ours = knownBeatsOf(track.beats.grids[matched->trackGrid]);
    bringBack(*lines, leader, leader.beats.grids[matched->referenceGrid], ours, *matched);
    const ReferenceBeats theirs(*lines, leader);
    std::vector<double> markedCounts;
    for (const Beat& beat : lines->beats) {
        if (isMark(leaderMarks, beat.time, kLeaderMark)) {
            markedCounts.push_back(beat.count);
        }
    }
    const Pairing pairing{theirs, markedCounts, ours, marks, matched->count, matched->tempo / kAsRecorded};
    // The step that keeps the beats on lines: a mark stays on one.
    const double unit = marks.empty() ? std::min(1.0, matched->count) : 1.0;
    const std::vector<Aim> first = aimsOf(pairing, matched->shift, matched->start);
    if (first.empty()) {
        return std::nullopt;
    }
    // One beat later, as long as the start is before 0:00.
    const double most = std::ceil(std::max(0.0, -matched->start) / (unit * theirs.period())) + 4.0;
    for (double later = 0.0; later <= most; later += 1.0) {
        double start = matched->start;
        if (later > 0.0) {
            double sum = 0.0;
            for (const Beat& beat : pairing.beats) {
                const double place = matched->shift + beat.count * pairing.count;
                sum += theirs.timeOf(place + later * unit) - theirs.timeOf(place);
            }
            start += sum / static_cast<double>(pairing.beats.size());
        }
        bool early = false;
        std::optional<LineMatch> result =
            bendAt(aimsOf(pairing, matched->shift + later * unit, start), pairing.speed, start, bend, early);
        if (early) {
            continue;
        }
        if (result.has_value()) {
            result->tempo = matched->tempo;
            result->leaderGrid = matched->referenceGrid;
            result->trackGrid = matched->trackGrid;
            result->count = matched->count;
        }
        return result;
    }
    return std::nullopt;
}

std::optional<Apart> apartFrom(const Placed& leader, const Placed& track, std::span<const double> leaderMarks) {
    if (leader.tempo == 0 || track.tempo == 0) {
        throw std::invalid_argument("a tempo of 0");
    }
    if (leader.beats.grids.empty() || track.beats.grids.empty()) {
        return std::nullopt;
    }
    const Pair pair = gridsOf(leader, track).value_or(Pair{});
    const Grid& grid = track.beats.grids[pair.trackGrid];
    const std::optional<Grid> lines =
        linesOfLeader(leader.beats.grids[pair.referenceGrid], leader.tempo / kAsRecorded, leaderMarks);
    const std::vector<Beat> beats = knownBeatsOf(grid);
    if (!lines.has_value() || !(grid.period > 0.0) || beats.empty()) {
        return std::nullopt;
    }
    const ReferenceBeats theirs(*lines, leader);
    // A beat on a beat of the leader that was left out of its lines sounds with it too: a copy is always together.
    Grid found = *lines;
    found.beats = knownBeatsOf(leader.beats.grids[pair.referenceGrid]);
    const ReferenceBeats heardThere(found, leader);
    const double speed = track.tempo / kAsRecorded;
    const double count = std::exp2(std::round(std::log2(grid.period / speed / theirs.period())));
    // The count of the leader at count 0 of the track, as most beats have it: the pairs come from the count.
    std::vector<double> offsets;
    for (const Beat& beat : beats) {
        offsets.push_back(theirs.countAt(track.start + beat.time / speed) - beat.count * count);
    }
    const double unit = std::min(1.0, count);
    const double shift = std::round(median(std::move(offsets)) / unit) * unit;

    Apart apart;
    std::size_t run = 0;
    std::size_t longest = 0;
    for (const Beat& beat : beats) {
        const double place = shift + beat.count * count;
        if (!isWhole(place)) {
            continue;
        }
        ++apart.known;
        const double at = track.start + beat.time / speed;
        const double off = std::min(std::fabs(at - theirs.timeOf(place)), std::fabs(at - heardThere.timeOf(place)));
        apart.most = std::max(apart.most, off);
        if (off > kFar) {
            apart.far.push_back(beat.time);
            longest = std::max(longest, ++run);
        } else {
            run = 0;
        }
    }
    if (apart.known == 0) {
        return std::nullopt;
    }
    apart.few = !apart.far.empty() && apart.far.size() * kFewOf <= apart.known && longest <= kLongestRun;
    return apart;
}

}  // namespace muffledduck::beat
