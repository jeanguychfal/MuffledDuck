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
constexpr double kJump = 0.10;        ///< More or less than the neighbors, at a found beat, says that it is wrong.
constexpr double kFarthestLead = 3.0;  ///< Of a pair of beats: how far past them they still say where one is.
constexpr double kLeaderMark = 0.05;   ///< Seconds: a beat of the leader that is a mark.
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
    double bump = 0;  ///< Of `by`: how far a mark of the leader is from where the beats beside it have it.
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

/// How far a beat is from where its neighbors have it, less what may be: below 0 it is where the player is. The
/// neighbors have it between the two beside it, and where the two before it, or the two after it, lead to. The nearest
/// of these counts, so that a change of speed, gradual or sudden, makes no beat wrong: only one that fits no side is. At
/// an end there is one side: the two next to it and the two beyond the first of these, so that a wrong neighbor says
/// nothing of a good end. Outside the first and the last beat nothing is known, and nothing is compared with it.
[[nodiscard]] double oddOfOne(const std::vector<Aim>& aims, std::size_t i, double by) {
    const std::size_t size = aims.size();
    double odd = std::numeric_limits<double>::infinity();
    double gap = 0.0;  ///< Of the neighbors that say the least.
    const auto say = [&](double there, double apart) {
        if (std::fabs(by - there) < odd) {
            odd = std::fabs(by - there);
            gap = apart;
        }
    };
    const auto leading = [&](std::size_t near, std::size_t far) {
        const double apart = aims[near].at - aims[far].at;
        const double share = (aims[i].at - aims[near].at) / apart;
        // Far past a pair of beats, they say nothing.
        if (std::fabs(share) <= kFarthestLead) {
            say(aims[near].by + share * (aims[near].by - aims[far].by), std::fabs(apart));
        }
    };
    if (i > 0 && i + 1 < size) {
        const double run = aims[i + 1].at - aims[i - 1].at;
        const double share = (aims[i].at - aims[i - 1].at) / run;
        say(aims[i - 1].by + share * (aims[i + 1].by - aims[i - 1].by), 0.5 * run);
    }
    if (i >= 2) {
        leading(i - 1, i - 2);
    }
    if (i + 2 < size) {
        leading(i + 1, i + 2);
    }
    if (i == 0 && size >= 4) {
        leading(2, 3);
    }
    if (i + 1 == size && size >= 4) {
        leading(size - 3, size - 4);
    }
    return std::isfinite(odd) ? odd - (2.0 * kWithin + 0.5 * kJump * gap) : -1.0;
}

/// As oddOfOne. A beat that a mark of the leader alone puts off is not wrong: the mark is trusted.
[[nodiscard]] double oddOf(const std::vector<Aim>& aims, std::size_t i) {
    const double odd = oddOfOne(aims, i, aims[i].by);
    return aims[i].bump == 0.0 ? odd : std::min(odd, oddOfOne(aims, i, aims[i].by - aims[i].bump));
}

/// Whether a found beat is not where the two beside it have it.
[[nodiscard]] bool isRough(const std::vector<Aim>& aims, std::size_t i) {
    if (aims[i].mark || i == 0 || i + 1 >= aims.size()) {
        return false;
    }
    const double run = aims[i + 1].at - aims[i - 1].at;
    const double share = (aims[i].at - aims[i - 1].at) / run;
    const double there = aims[i - 1].by + share * (aims[i + 1].by - aims[i - 1].by);
    return std::fabs(aims[i].by - there) > 2.0 * kWithin + 0.25 * kJump * run;
}

/// Leaves out wrong beats: first, one by one, the found beat that is the farthest from where its neighbors have it, as
/// long as one needs over 10% more or less than they do; then, while the string has a part out of the limits, the
/// farthest beat of such a part. `leftOut` gets their sound times. False: over a quarter of them left out or rough, as of
/// beats that have no tempo, or a part stays out.
[[nodiscard]] bool dropWrong(std::vector<Aim>& aims, double speed, std::vector<double>& leftOut) {
    const std::size_t all = aims.size();
    const auto leaveOut = [&aims, &leftOut, all](std::size_t beat) {
        leftOut.push_back(aims[beat].time);
        aims.erase(aims.begin() + static_cast<std::ptrdiff_t>(beat));
        return 4 * leftOut.size() <= all;
    };
    std::vector<double> odds;
    for (std::size_t i = 0; i < aims.size(); ++i) {
        odds.push_back(aims[i].mark ? -1.0 : oddOf(aims, i));
    }
    while (!odds.empty()) {
        const auto worst = std::max_element(odds.begin(), odds.end());
        if (!(*worst > 0.0)) {
            break;
        }
        const std::size_t beat = static_cast<std::size_t>(worst - odds.begin());
        odds.erase(worst);
        if (!leaveOut(beat)) {
            return false;
        }
        // Only those near it have other neighbors now.
        for (std::size_t i = beat - std::min<std::size_t>(beat, 4); i < std::min(aims.size(), beat + 4); ++i) {
            odds[i] = aims[i].mark ? -1.0 : oddOf(aims, i);
        }
    }
    while (true) {
        const std::vector<Knot> knots = stringOf(aims, kWithin);
        std::size_t worst = aims.size();
        double odd = -std::numeric_limits<double>::infinity();
        for (std::size_t i = 0; i < knots.size(); ++i) {
            const std::size_t beat = knots[i].beat;
            const bool out =
                !inLimits(speed, slopeOf(aims, knots, i)) || !inLimits(speed, slopeOf(aims, knots, i + 1));
            if (out && oddOf(aims, beat) > odd) {
                worst = beat;
                odd = oddOf(aims, beat);
            }
        }
        if (worst == aims.size()) {
            break;
        }
        if (!leaveOut(worst)) {
            return false;
        }
    }
    std::size_t rough = leftOut.size();
    for (std::size_t i = 0; i < aims.size(); ++i) {
        rough += isRough(aims, i) ? 1u : 0u;
    }
    std::sort(leftOut.begin(), leftOut.end());
    return 4 * rough <= all;
}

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
        aims.push_back(
            {line / speed, (beat.time - line) / speed, beat.time, isMark(marks, beat.time, kLeaderMark)});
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

/// What a match along the lines knows of the two.
struct Pairing {
    const ReferenceBeats& leader;
    std::vector<double> leaderMarks;  ///< The counts of the lines of the leader that are marks of it.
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

std::optional<LineMatch> matchLines(const Placed& leader, const Placed& track, std::span<const double> marks,
                                    bool bend, std::span<const double> leaderMarks) {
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
        linesOfLeader(leader.beats.grids[matched->referenceGrid], leader.tempo / kAsRecorded, leaderMarks);
    if (!lines.has_value()) {
        return std::nullopt;
    }
    const ReferenceBeats theirs(*lines, leader);
    std::vector<double> markedCounts;
    for (const Beat& beat : lines->beats) {
        if (isMark(leaderMarks, beat.time, kLeaderMark)) {
            markedCounts.push_back(beat.count);
        }
    }
    const Pairing pairing{theirs, markedCounts, knownBeatsOf(track.beats.grids[matched->trackGrid]), marks,
                          matched->count, matched->tempo / kAsRecorded};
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
