#include "muffledduck/beat/Marks.hpp"

#include "KnownBeats.hpp"
#include "LeastSquares.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <limits>
#include <numbers>
#include <stdexcept>

namespace muffledduck::beat {
namespace {

// Counting the beats between marks where no beat was found.
constexpr double kTapError = 0.0173;  ///< Seconds: how far a tap is off, as one standard deviation.
constexpr double kWaver = 0.01;       ///< Of the beats of a gap: how far the player is off.
constexpr double kHalfBeat = 0.5;
constexpr std::size_t kLocalMarks = 6;
constexpr double kLocalSpan = 8.0;       ///< Beats.
constexpr double kMostByNeighbor = 4.0;  ///< Beats that the period of a neighbor counts surely.

constexpr double kSpacingSpan = 8.0;  ///< Beats: from here on the marks space a found beat themselves.
constexpr double kMostAhead = 16.0;   ///< Beats from the marks to the next one.
constexpr double kLeastAhead = 1.0;   ///< Beats counted, for marks that are on one beat.
constexpr double kTooClose = 0.15;    ///< Seconds: two marks nearer than this are one.

// The known beats (ADR 0024).
constexpr double kOffbeat = 0.08;   ///< Seconds: marks this far from the found beats, in the median, move them all.
constexpr double kDisagree = 0.25;  ///< Of a beat: marks that differ more than this from each other count alone.
constexpr double kBeside = 2.0;     ///< Beats: how near a found beat is, to say where one is expected.
constexpr double kLeastGap = 0.25;  ///< Of the beats between a mark and a found beat.

/// The count at `time` along the found beat: on its line if steady, else between its beats.
[[nodiscard]] double countAt(const Grid& found, double time) {
    if (found.steady || found.beats.size() < 2) {
        return (time - found.first) / found.period;
    }
    const std::vector<Beat>& beats = found.beats;
    if (time <= beats.front().time) {
        return beats.front().count + (time - beats.front().time) / found.period;
    }
    if (time >= beats.back().time) {
        return beats.back().count + (time - beats.back().time) / found.period;
    }
    const auto next = std::upper_bound(beats.begin(), beats.end(), time,
                                       [](double value, const Beat& beat) { return value < beat.time; });
    const Beat& before = *(next - 1);
    return before.count + (time - before.time) / (next->time - before.time) * (next->count - before.count);
}

/// The time of the beat of `found` that is nearest to `time`.
[[nodiscard]] double nearestBeat(const Grid& found, double time) {
    const double count = std::round(countAt(found, time));
    if (found.steady || found.beats.size() < 2) {
        return found.first + count * found.period;
    }
    const std::vector<Beat>& beats = found.beats;
    if (count <= beats.front().count) {
        return beats.front().time + (count - beats.front().count) * found.period;
    }
    if (count >= beats.back().count) {
        return beats.back().time + (count - beats.back().count) * found.period;
    }
    const auto next = std::upper_bound(beats.begin(), beats.end(), count,
                                       [](double value, const Beat& beat) { return value < beat.count; });
    const Beat& before = *(next - 1);
    return before.time + (count - before.count) / (next->count - before.count) * (next->time - before.time);
}

struct Spacing {
    double period = 0;
    double squares = 0;  ///< Of the counts from their mean.
};

/// Of the marks `counted`, in the order in which they were counted: the last 6, or all if these span under 8 beats.
[[nodiscard]] Spacing spacingOf(std::span<const double> marks, std::span<const double> counts,
                                const std::vector<std::size_t>& counted) {
    std::size_t from = counted.size() > kLocalMarks ? counted.size() - kLocalMarks : 0;
    const auto less = [&counts](std::size_t a, std::size_t b) { return counts[a] < counts[b]; };
    const auto ends = std::minmax_element(counted.begin() + static_cast<std::ptrdiff_t>(from), counted.end(), less);
    if (counts[*ends.second] - counts[*ends.first] < kLocalSpan) {
        from = 0;
    }
    std::vector<double> x;
    std::vector<double> y;
    double mean = 0.0;
    for (std::size_t i = from; i < counted.size(); ++i) {
        x.push_back(counts[counted[i]]);
        y.push_back(marks[counted[i]]);
        mean += x.back();
    }
    mean /= static_cast<double>(x.size());
    Spacing spacing;
    for (const double count : x) {
        spacing.squares += (count - mean) * (count - mean);
    }
    // At least two different counts: the first two marks counted are one beat or more apart.
    spacing.period = fitLine(x, y, std::vector<double>(x.size(), 1.0))->slope;
    return spacing;
}

struct Counts {
    std::vector<double> counts;  ///< One for each mark.
    std::optional<double> unsure;
};

/// The whole number of beats, at least 1, that brings the period of a gap nearest to `likely`, in octaves.
[[nodiscard]] double beatsNearest(double gap, double likely) {
    const double beats = gap / likely;
    const double below = std::max(1.0, std::floor(beats));
    const double above = below + 1.0;
    return std::fabs(std::log2(beats / below)) <= std::fabs(std::log2(beats / above)) ? below : above;
}

/// Without a found beat: the two nearest marks first, then outwards, one gap at a time, the shorter one first.
/// Without a `neighbor`, the two nearest of three or more marks are one beat apart.
[[nodiscard]] Counts countMarks(std::span<const double> marks, double likely, bool neighbor) {
    Counts result;
    result.counts.assign(marks.size(), 0.0);
    std::size_t low = 0;
    for (std::size_t i = 1; i + 1 < marks.size(); ++i) {
        if (marks[i + 1] - marks[i] < marks[low + 1] - marks[low]) {
            low = i;
        }
    }
    std::size_t high = low + 1;
    result.counts[high] = marks.size() == 2 || neighbor ? beatsNearest(marks[high] - marks[low], likely) : 1.0;
    if (neighbor && result.counts[high] > kMostByNeighbor) {
        result.unsure = 0.5 * (marks[low] + marks[high]);
    }
    std::vector<std::size_t> counted{low, high};
    while (low > 0 || high + 1 < marks.size()) {
        const double before = low > 0 ? marks[low] - marks[low - 1] : std::numeric_limits<double>::infinity();
        const double after =
            high + 1 < marks.size() ? marks[high + 1] - marks[high] : std::numeric_limits<double>::infinity();
        const bool backwards = before < after;
        const double gap = backwards ? before : after;
        const Spacing spacing = spacingOf(marks, result.counts, counted);
        const double x = gap / spacing.period;
        const double beats = std::max(1.0, std::round(x));
        const double tapping = 2.0 * kTapError * beats / (spacing.period * std::sqrt(spacing.squares));
        const bool sure = std::fabs(x - beats) + std::hypot(tapping, kWaver * beats) < kHalfBeat;
        if (!sure) {
            const std::size_t start = backwards ? low - 1 : high;
            const double middle = 0.5 * (marks[start] + marks[start + 1]);
            result.unsure = std::min(middle, result.unsure.value_or(middle));
        }
        if (backwards) {
            result.counts[low - 1] = result.counts[low] - beats;
            counted.push_back(--low);
        } else {
            result.counts[high + 1] = result.counts[high] + beats;
            counted.push_back(++high);
        }
    }
    return result;
}

/// Twice as many beats as are counted after the last mark, or else before the first.
[[nodiscard]] std::optional<double> nextPlace(std::span<const double> marks, double span, double period,
                                              double soundSeconds) {
    const double ahead = std::min(2.0 * span, kMostAhead) * period;
    if (ahead <= 0.0) {
        return std::nullopt;
    }
    if (marks.back() + ahead <= soundSeconds) {
        return marks.back() + ahead;
    }
    if (marks.front() - ahead >= 0.0) {
        return marks.front() - ahead;
    }
    return std::nullopt;
}

/// How much later `mark`, at `count`, is than the found beats beside it have that count. Empty: none beside it. The
/// found beat of that count itself is not asked: it may be the wrong one that the mark replaces.
[[nodiscard]] std::optional<double> offsetOf(const std::vector<Beat>& found, double period, double mark, double count) {
    const Beat* before = nullptr;
    const Beat* after = nullptr;
    for (const Beat& beat : found) {
        if (beat.count < count) {
            before = &beat;
        } else if (beat.count > count) {
            after = &beat;
            break;
        }
    }
    const bool nearBefore = before != nullptr && count - before->count <= kBeside;
    const bool nearAfter = after != nullptr && after->count - count <= kBeside;
    if (!nearBefore && !nearAfter) {
        return std::nullopt;
    }
    if (before != nullptr && after != nullptr) {
        const double share = (count - before->count) / (after->count - before->count);
        return mark - (before->time + share * (after->time - before->time));
    }
    const Beat& near = before != nullptr ? *before : *after;
    return mark - (near.time + period * (count - near.count));
}

/// One beat for each count: the mark that comes first.
[[nodiscard]] std::vector<Beat> onePerCount(std::span<const double> marks, std::span<const double> counts) {
    std::vector<Beat> beats;
    for (std::size_t i = 0; i < marks.size(); ++i) {
        if (beats.empty() || counts[i] > beats.back().count) {
            beats.push_back({marks[i], counts[i]});
        }
    }
    return beats;
}

struct Recount {
    std::vector<double> counts;  ///< One for each mark.
    double base = 0;             ///< The count of the found beat that is count 0 here.
};

/// The marks counted from the shift that they have in common, on the circle of one beat of `found`: marks about half a
/// beat from the found beats all count on the same side, where each rounded alone would not. The first mark gets the
/// count `first`.
[[nodiscard]] Recount onOneSide(std::span<const double> marks, const Grid& found, double first) {
    double sines = 0.0;
    double cosines = 0.0;
    for (const double mark : marks) {
        const double angle = 2.0 * std::numbers::pi * countAt(found, mark);
        sines += std::sin(angle);
        cosines += std::cos(angle);
    }
    const double shift = std::atan2(sines, cosines) / (2.0 * std::numbers::pi);
    Recount recount;
    for (const double mark : marks) {
        recount.counts.push_back(std::round(countAt(found, mark) - shift));
    }
    recount.base = recount.counts.front() - first;
    for (double& count : recount.counts) {
        count -= recount.base;
    }
    return recount;
}

/// The known beats of ADR 0024: the marks, and the found beats that hold, counted as `onOneSide` has the marks. Marks
/// that disagree count alone, at their `counts`, those of `grid`.
[[nodiscard]] Grid knownOf(std::span<const double> marks, std::span<const double> counts, const Grid* found,
                           const Grid& grid) {
    Grid known = grid;
    known.steady = false;
    known.beats = onePerCount(marks, counts);
    if (found == nullptr) {
        return known;
    }
    const Recount recount = onOneSide(marks, *found, counts.front());
    const std::vector<Beat> kept = onePerCount(marks, recount.counts);
    std::vector<Beat> theirs = knownBeatsOf(*found);
    for (Beat& beat : theirs) {
        beat.count -= recount.base;
    }
    std::vector<double> offsets;
    for (const Beat& mark : kept) {
        if (const std::optional<double> offset = offsetOf(theirs, found->period, mark.time, mark.count)) {
            offsets.push_back(*offset);
        }
    }
    double moved = 0.0;
    if (!offsets.empty()) {
        const auto ends = std::minmax_element(offsets.begin(), offsets.end());
        if (*ends.second - *ends.first > kDisagree * found->period) {
            return known;
        }
        const double middle = median(offsets);
        moved = std::fabs(middle) > kOffbeat ? middle : 0.0;
    }
    known.beats.clear();
    std::size_t next = 0;  // The first mark that is not in yet.
    for (const Beat& beat : theirs) {
        while (next < kept.size() && kept[next].count <= beat.count) {
            known.beats.push_back(kept[next++]);
        }
        const Beat at{beat.time + moved, beat.count};
        // A found beat that is nearly on the one before or after it is not of its count.
        const auto apart = [&found](const Beat& before, const Beat& after) {
            return after.count > before.count &&
                   after.time - before.time >= kLeastGap * found->period * (after.count - before.count);
        };
        if ((known.beats.empty() || apart(known.beats.back(), at)) && (next == kept.size() || apart(at, kept[next]))) {
            known.beats.push_back(at);
        }
    }
    known.beats.insert(known.beats.end(), kept.begin() + static_cast<std::ptrdiff_t>(next), kept.end());
    return known;
}

/// A single mark: the found beat, moved so that one of its beats is on the mark, or the mark alone.
[[nodiscard]] MarkedBeats oneMark(double mark, const Grid* found) {
    MarkedBeats result;
    Grid& grid = result.grid;
    if (found == nullptr) {
        grid.steady = true;
        grid.first = mark;
        grid.strength = 1.0f;
        grid.beats.push_back({mark, 0.0});
        result.known = grid;
        result.known.steady = false;
        return result;
    }
    const double moved = mark - nearestBeat(*found, mark);
    grid = *found;
    grid.first += moved;
    const double base = grid.beats.empty() ? 0.0 : grid.beats.front().count;
    grid.first += base * grid.period;
    for (Beat& beat : grid.beats) {
        beat.time += moved;
        beat.count -= base;
    }
    const std::vector<double> at{mark};
    const std::vector<double> count{std::round(countAt(*found, mark)) - base};
    result.known = knownOf(at, count, found, grid);
    return result;
}

}  // namespace

MarkedBeats beatsOfMarks(std::span<const double> marks, const Grid* found, double likely, double soundSeconds,
                         bool neighbor) {
    if (marks.empty()) {
        throw std::invalid_argument("no mark");
    }
    for (std::size_t i = 0; i < marks.size(); ++i) {
        if (!std::isfinite(marks[i]) || (i > 0 && marks[i] <= marks[i - 1])) {
            throw std::invalid_argument("marks out of order");
        }
    }
    if (!(likely > 0.0)) {
        throw std::invalid_argument("no likely period");
    }
    if (found != nullptr && !(found->period > 0.0)) {
        found = nullptr;
    }
    std::vector<double> kept{marks.front()};
    for (const double mark : marks) {
        if (mark - kept.back() >= kTooClose) {
            kept.push_back(mark);
        }
    }
    marks = kept;
    if (marks.size() == 1) {
        return oneMark(marks.front(), found);
    }

    Counts counted;
    if (found != nullptr) {
        for (const double mark : marks) {
            counted.counts.push_back(std::round(countAt(*found, mark)));
        }
    } else {
        counted = countMarks(marks, likely, neighbor);
    }
    std::vector<double>& counts = counted.counts;
    const double base = counts.front();
    for (double& count : counts) {
        count -= base;
    }

    // The marks space the lines; a found beat does so under 8 beats, which is more exact, and they only move it.
    std::optional<Line> line;
    if (found == nullptr || counts.back() >= kSpacingSpan) {
        line = fitLine(counts, marks, std::vector<double>(marks.size(), 1.0));
    }
    if (!line.has_value() || !(line->slope > 0.0)) {
        double meanMark = 0.0;
        double meanCount = 0.0;
        for (std::size_t i = 0; i < marks.size(); ++i) {
            meanMark += marks[i] / static_cast<double>(marks.size());
            meanCount += counts[i] / static_cast<double>(marks.size());
        }
        line = Line{found->period, meanMark - found->period * meanCount};
    }

    MarkedBeats result;
    result.unsure = counted.unsure;
    Grid& grid = result.grid;
    grid.first = line->at0;
    grid.period = line->slope;
    grid.strength = 1.0f;
    grid.steady = true;
    const double perBeat = linesPerMinute(grid) * grid.period / 60.0;
    for (std::size_t i = 0; i < marks.size(); ++i) {
        grid.beats.push_back({marks[i], counts[i]});
        result.apart = std::max(result.apart, std::fabs(marks[i] - grid.first - grid.period * counts[i]));
        if (i > 0 && counts[i] > counts[i - 1]) {
            const double bpm = 60.0 * perBeat * (counts[i] - counts[i - 1]) / (marks[i] - marks[i - 1]);
            result.slowest = result.slowest > 0.0 ? std::min(result.slowest, bpm) : bpm;
            result.fastest = std::max(result.fastest, bpm);
        }
    }
    result.known = knownOf(marks, counts, found, grid);
    result.next = nextPlace(marks, std::max(kLeastAhead, counts.back()), grid.period, soundSeconds);
    return result;
}

std::vector<double> linesAcross(const Grid& grid, double soundSeconds) {
    std::vector<double> lines;
    if (!(grid.period > 0.0) || !(soundSeconds > 0.0)) {
        return lines;
    }
    // linesPerMinute counts the lines halfway of a slow beat.
    const double step = 60.0 / linesPerMinute(grid);
    if (!grid.steady && !grid.beats.empty()) {
        const std::vector<double> between = linesOf(grid);
        for (double line = between.front() - step; line >= 0.0; line -= step) {
            lines.push_back(line);
        }
        std::reverse(lines.begin(), lines.end());
        lines.insert(lines.end(), between.begin(), between.end());
        for (double line = between.back() + step; line <= soundSeconds; line += step) {
            lines.push_back(line);
        }
        std::erase_if(lines, [soundSeconds](double line) { return line < 0.0 || line > soundSeconds; });
        return lines;
    }
    const long long last = static_cast<long long>(std::floor((soundSeconds - grid.first) / step));
    for (long long count = static_cast<long long>(std::ceil(-grid.first / step)); count <= last; ++count) {
        lines.push_back(grid.first + step * static_cast<double>(count));
    }
    return lines;
}

}  // namespace muffledduck::beat
