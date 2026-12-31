#include "muffledduck/beat/Lines.hpp"

#include "KnownBeats.hpp"
#include "LeastSquares.hpp"
#include "MatchFrom.hpp"
#include "ReferenceBeats.hpp"

#include <algorithm>
#include <cmath>
#include <iterator>
#include <limits>
#include <stdexcept>
#include <utility>

namespace muffledduck::beat {
namespace {

constexpr double kWithin = 0.02;  ///< Seconds: how near its line a known beat is brought.
constexpr double kWider = 0.005;  ///< Added to it until the bends fit.
constexpr std::size_t kMostBends = 1000;
constexpr double kJump = 0.10;  ///< A change of speed at a found beat that says it is wrong.
constexpr double kSlowest = 0.7;
constexpr double kFastest = 1.5;
constexpr double kFar = 0.03;             ///< Seconds: apartFrom.
constexpr std::size_t kFewOf = 10;        ///< "mark near": 1 in 10 at most,
constexpr std::size_t kLongestRun = 4;    ///< never over 4 in a row.
constexpr double kSamePlace = 0.005;      ///< Seconds.
constexpr double kShortestStart = 0.05;   ///< Seconds of sound: a shorter one is not stretched on its own.
constexpr double kWhole = 1e-6;           ///< Of a beat.
constexpr double kSameBeat = 0.001;       ///< Seconds: a beat that is a mark.

/// A beat: `at` is where it is heard at one speed, `by` how much later its line is.
struct Aim {
    double at = 0;
    double by = 0;
    double time = 0;  ///< Seconds of the sound.
    bool mark = false;
};

/// A place where the string bends: the beat that it is at, in the aims, and how much later it is heard there.
struct Knot {
    std::size_t beat = 0;
    double by = 0;
};

/// The tightest string through `by` +- `within` of each aim, flat before the first and after the last (ADR 0024). One
/// knot: all go later by the same. None: nothing moves.
[[nodiscard]] std::vector<Knot> stringOf(const std::vector<Aim>& aims, double within) {
    std::vector<Knot> knots;
    const std::size_t size = aims.size();
    if (size == 0) {
        return knots;
    }
    const auto low = [&aims, within](std::size_t i) { return aims[i].by - within; };
    const auto high = [&aims, within](std::size_t i) { return aims[i].by + within; };

    // How long one constant does.
    std::size_t lowest = 0;
    std::size_t highest = 0;
    std::size_t from = size;
    double value = 0.0;
    for (std::size_t i = 1; i < size; ++i) {
        if (low(i) > high(highest)) {
            from = highest;
            value = high(highest);
            break;
        }
        if (high(i) < low(lowest)) {
            from = lowest;
            value = low(lowest);
            break;
        }
        if (low(i) > low(lowest)) {
            lowest = i;
        }
        if (high(i) < high(highest)) {
            highest = i;
        }
    }
    if (from == size) {
        const double constant = std::clamp(0.0, low(lowest), high(highest));
        if (constant != 0.0) {
            knots.push_back({0, constant});
        }
        return knots;
    }
    knots.push_back({from, value});

    while (from + 1 < size) {
        // The slopes from the last knot that pass all beats so far.
        double least = -std::numeric_limits<double>::infinity();
        double most = std::numeric_limits<double>::infinity();
        std::size_t leastAt = from;
        std::size_t mostAt = from;
        std::size_t next = size;
        double nextValue = 0.0;
        for (std::size_t i = from + 1; i < size; ++i) {
            const double run = aims[i].at - aims[from].at;
            const double down = (low(i) - value) / run;
            const double up = (high(i) - value) / run;
            if (down > most) {
                next = mostAt;
                nextValue = high(mostAt);
                break;
            }
            if (up < least) {
                next = leastAt;
                nextValue = low(leastAt);
                break;
            }
            if (down >= least) {
                least = down;
                leastAt = i;
            }
            if (up <= most) {
                most = up;
                mostAt = i;
            }
        }
        if (next == size) {
            if (least <= 0.0 && most >= 0.0) {
                break;
            }
            next = least > 0.0 ? leastAt : mostAt;
            nextValue = least > 0.0 ? low(next) : high(next);
        }
        from = next;
        value = nextValue;
        knots.push_back({from, value});
    }
    return knots;
}

/// The change of time heard for each second of one speed, from knot i - 1 to knot i; 0 outside.
[[nodiscard]] double slopeOf(const std::vector<Aim>& aims, const std::vector<Knot>& knots, std::size_t i) {
    if (i == 0 || i >= knots.size()) {
        return 0.0;
    }
    return (knots[i].by - knots[i - 1].by) / (aims[knots[i].beat].at - aims[knots[i - 1].beat].at);
}

/// Whether a part of this slope is heard within 70 to 150% of the recording, at `speed`.
[[nodiscard]] bool inLimits(double speed, double slope) {
    return 1.0 + slope > 0.0 && speed / (1.0 + slope) >= kSlowest - 1e-9 && speed / (1.0 + slope) <= kFastest + 1e-9;
}

/// How far a beat is from where its neighbors have it. At an end there are beats on one side only: the two next to it
/// or the two after the first of these, whichever says less, so that a wrong neighbor says nothing of a good end.
[[nodiscard]] double oddOf(const std::vector<Aim>& aims, std::size_t i) {
    const std::size_t size = aims.size();
    if (size < 3) {
        return size < 2 ? 0.0 : std::fabs(aims[0].by - aims[1].by);
    }
    if (i > 0 && i + 1 < size) {
        const double share = (aims[i].at - aims[i - 1].at) / (aims[i + 1].at - aims[i - 1].at);
        return std::fabs(aims[i].by - (aims[i - 1].by + share * (aims[i + 1].by - aims[i - 1].by)));
    }
    const auto from = [&aims, i, size](std::size_t skipped) {
        const Aim& near = aims[i == 0 ? 1 + skipped : size - 2 - skipped];
        const Aim& far = aims[i == 0 ? 2 + skipped : size - 3 - skipped];
        const double share = std::min(1.0, std::fabs(aims[i].at - near.at) / std::fabs(near.at - far.at));
        return std::fabs(aims[i].by - (near.by + share * (near.by - far.by)));
    };
    return size < 4 ? from(0) : std::min(from(0), from(1));
}

/// Leaves out wrong beats: while the string changes the speed too much at a found beat, or has a part out of the limits,
/// the worst such beat. `leftOut` gets their sound times. False: over a quarter of them, or a part stays out.
[[nodiscard]] bool dropWrong(std::vector<Aim>& aims, double speed, std::vector<double>& leftOut) {
    const std::size_t all = aims.size();
    for (const bool limits : {false, true}) {
        while (true) {
            const std::vector<Knot> knots = stringOf(aims, kWithin);
            std::size_t worst = aims.size();
            double odd = -1.0;
            for (std::size_t i = 0; i < knots.size(); ++i) {
                const std::size_t beat = knots[i].beat;
                const bool wrong =
                    limits ? !inLimits(speed, slopeOf(aims, knots, i)) || !inLimits(speed, slopeOf(aims, knots, i + 1))
                           : !aims[beat].mark &&
                                 std::fabs(slopeOf(aims, knots, i + 1) - slopeOf(aims, knots, i)) > kJump;
                if (wrong && oddOf(aims, beat) > odd) {
                    worst = beat;
                    odd = oddOf(aims, beat);
                }
            }
            if (worst == aims.size()) {
                break;
            }
            leftOut.push_back(aims[worst].time);
            aims.erase(aims.begin() + static_cast<std::ptrdiff_t>(worst));
            if (4 * leftOut.size() > all) {
                return false;
            }
        }
    }
    std::sort(leftOut.begin(), leftOut.end());
    return true;
}

/// The lines of the leader: its known beats without its own wrong ones, by the same rule against its average line.
/// Empty: no beats, or too many of them wrong.
[[nodiscard]] std::optional<Grid> linesOfLeader(const Grid& grid, double speed) {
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
    std::vector<Aim> aims;
    for (const Beat& beat : lines.beats) {
        aims.push_back({beat.time / speed, (average->at0 + average->slope * beat.count - beat.time) / speed, beat.time});
    }
    std::vector<double> leftOut;
    // Its speed is its own: only the jumps say that a beat is wrong.
    if (!dropWrong(aims, 1.0, leftOut)) {
        return std::nullopt;
    }
    std::erase_if(lines.beats, [&leftOut](const Beat& beat) {
        return std::binary_search(leftOut.begin(), leftOut.end(), beat.time);
    });
    return lines;
}

[[nodiscard]] bool isWhole(double value) { return std::fabs(value - std::round(value)) < kWhole; }

/// What a match along the lines knows of the two.
struct Pairing {
    const ReferenceBeats& leader;
    std::vector<Beat> beats;  ///< Of the track.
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
        const bool mark = std::any_of(pairing.marks.begin(), pairing.marks.end(), [&beat](double each) {
            return std::fabs(each - beat.time) < kSameBeat;
        });
        aims.push_back({at, pairing.leader.timeOf(place) - at, beat.time, mark});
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

std::optional<LineMatch> matchLines(const Placed& leader, const Placed& track, std::span<const double> marks,
                                    bool bend) {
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
    const std::optional<Grid> lines =
        linesOfLeader(leader.beats.grids[matched->referenceGrid], leader.tempo / kAsRecorded);
    if (!lines.has_value()) {
        return std::nullopt;
    }
    const ReferenceBeats theirs(*lines, leader);
    const Pairing pairing{theirs, knownBeatsOf(track.beats.grids[matched->trackGrid]), marks, matched->count,
                          matched->tempo / kAsRecorded};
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

std::optional<Apart> apartFrom(const Placed& leader, const Placed& track) {
    if (leader.tempo == 0 || track.tempo == 0) {
        throw std::invalid_argument("a tempo of 0");
    }
    if (leader.beats.grids.empty() || track.beats.grids.empty()) {
        return std::nullopt;
    }
    const Pair pair = gridsOf(leader, track).value_or(Pair{});
    const Grid& grid = track.beats.grids[pair.trackGrid];
    const std::optional<Grid> lines =
        linesOfLeader(leader.beats.grids[pair.referenceGrid], leader.tempo / kAsRecorded);
    const std::vector<Beat> beats = knownBeatsOf(grid);
    if (!lines.has_value() || !(grid.period > 0.0) || beats.empty()) {
        return std::nullopt;
    }
    const ReferenceBeats theirs(*lines, leader);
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
        const double off = std::fabs(track.start + beat.time / speed - theirs.timeOf(place));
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
