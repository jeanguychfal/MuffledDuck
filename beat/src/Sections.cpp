#include "muffledduck/beat/Sections.hpp"

#include "LeastSquares.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdlib>
#include <stdexcept>

namespace muffledduck::beat {
namespace {

constexpr double kAsRecorded = 10000.0;  ///< 100%.
constexpr double kSlowest = 7000.0;
constexpr double kFastest = 15000.0;
constexpr double kHold = 1e-3;        ///< Of a knot to where it was before the fit, against 1 for a beat.
constexpr double kFarthest = 0.3;     ///< Seconds: a beat that stays farther from its place means "not sure".
constexpr long long kSameTempo = 2;   ///< 0.02%.
constexpr double kSamePlace = 0.005;  ///< Seconds.
constexpr double kNoSpread = 1e-12;   ///< Squared seconds: the beats are all at one place.

void check(std::span<const Section> sections) {
    if (sections.empty()) {
        throw std::invalid_argument("no section");
    }
    for (const Section& section : sections) {
        if (!(section.length > 0.0) || !std::isfinite(section.length)) {
            throw std::invalid_argument("a section without length");
        }
        if (section.tempo < kSlowest || section.tempo > kFastest) {
            throw std::invalid_argument("a tempo that no section has");
        }
    }
}

/// The strongest grid. Null: no beat.
[[nodiscard]] const Grid* gridOf(const Section& section) {
    if (section.beats.grids.empty()) {
        return nullptr;
    }
    const Grid& grid = section.beats.grids.front();
    return grid.period > 0.0 && !grid.beats.empty() ? &grid : nullptr;
}

/// Seconds on the time line for each second of a section.
[[nodiscard]] double slopeOf(std::uint32_t tempo) { return kAsRecorded / tempo; }

/// The beats of the reference as heard: the count at a time and the time of a count, along its line outside them.
class ReferenceTime {
public:
    ReferenceTime(const Grid& grid, const Placed& placed) : m_period(grid.period * slopeOf(placed.tempo)) {
        for (const Beat& beat : grid.beats) {
            m_times.push_back(placed.start + beat.time * slopeOf(placed.tempo));
            m_counts.push_back(beat.count);
        }
    }

    [[nodiscard]] double period() const noexcept { return m_period; }
    [[nodiscard]] double countAt(double time) const { return between(m_times, m_counts, time, 1.0 / m_period); }
    [[nodiscard]] double timeOf(double count) const { return between(m_counts, m_times, count, m_period); }
    /// The time of the beat nearest to `time`.
    [[nodiscard]] double nearestBeat(double time) const { return timeOf(std::round(countAt(time))); }

private:
    [[nodiscard]] static double between(const std::vector<double>& from, const std::vector<double>& to, double x,
                                        double outside) {
        if (x <= from.front()) {
            return to.front() + (x - from.front()) * outside;
        }
        if (x >= from.back()) {
            return to.back() + (x - from.back()) * outside;
        }
        const std::size_t next = static_cast<std::size_t>(std::upper_bound(from.begin(), from.end(), x) - from.begin());
        const double share = (x - from[next - 1]) / (from[next] - from[next - 1]);
        return to[next - 1] + share * (to[next] - to[next - 1]);
    }

    double m_period;
    std::vector<double> m_times;
    std::vector<double> m_counts;
};

/// A beat of a section and where the reference has it.
struct Point {
    double fitted = 0;  ///< Seconds of the section: on its line if steady.
    double beat = 0;    ///< Seconds of the section: the beat or mark itself.
    double target = 0;  ///< On the time line.
};

/// Where the line of a steady grid, or else the grid itself, has a beat.
[[nodiscard]] double onLine(const Grid& grid, const Beat& beat) {
    return grid.steady ? grid.first + grid.period * beat.count : beat.time;
}

/// The beats of `grid`, `ratio` beats of the reference for one, the first one on the count `first`.
[[nodiscard]] std::vector<Point> pointsOf(const Grid& grid, const ReferenceTime& reference, double first,
                                          double ratio) {
    std::vector<Point> points;
    for (const Beat& beat : grid.beats) {
        const double count = first + (beat.count - grid.beats.front().count) * ratio;
        points.push_back({onLine(grid, beat), beat.time, reference.timeOf(count)});
    }
    return points;
}

/// The slope of the line through (0, `at`) that is nearest to `points`; `otherwise` if they do not give one.
[[nodiscard]] double slopeFrom(double at, const std::vector<Point>& points, double otherwise) {
    double xx = 0.0;
    double xy = 0.0;
    for (const Point& point : points) {
        xx += point.fitted * point.fitted;
        xy += point.fitted * (point.target - at);
    }
    return xx > kNoSpread && xy > 0.0 ? xy / xx : otherwise;
}

/// The first section that has beats to match; the number of sections if none has.
[[nodiscard]] std::size_t anchorOf(std::span<const Section> sections) {
    std::size_t i = 0;
    while (i < sections.size() && (sections[i].kept || gridOf(sections[i]) == nullptr)) {
        ++i;
    }
    return i;
}

/// The beats of every section, counted on the reference, and the places where the sections start and end. A "knot" is
/// the time on the time line of the start of a section, which is the end of the one before.
struct Counted {
    std::size_t first = 0;  ///< The anchor.
    std::size_t last = 0;   ///< The last section with beats to match.
    std::vector<std::vector<Point>> points;
    std::vector<double> knots;  ///< From that of `first` to the end of `last`.
};

/// The anchor where `match` puts it, then forward, one section after the other (ADR 0023, Match).
/// `later`: whole beats of the reference to add to every count.
[[nodiscard]] Counted countFrom(const ReferenceTime& reference, std::span<const Section> sections, std::size_t first,
                                const Matched& anchor, double later) {
    Counted counted;
    counted.first = first;
    counted.last = first;
    counted.points.resize(sections.size());

    // The anchor: a line through its beats on those of the reference.
    const Grid& grid = *gridOf(sections[first]);
    double slope = slopeOf(anchor.tempo);
    const double count = std::round(reference.countAt(anchor.start + onLine(grid, grid.beats.front()) * slope)) + later;
    counted.points[first] = pointsOf(grid, reference, count, anchor.count);
    std::vector<double> x;
    std::vector<double> y;
    for (const Point& point : counted.points[first]) {
        x.push_back(point.fitted);
        y.push_back(point.target);
    }
    double knot = 0.0;
    const std::optional<Line> line = fitLine(x, y, std::vector<double>(x.size(), 1.0));
    if (line.has_value() && line->slope > 0.0) {
        slope = line->slope;
        knot = line->at0;
    } else {
        for (std::size_t i = 0; i < x.size(); ++i) {
            knot += (y[i] - slope * x[i]) / static_cast<double>(x.size());
        }
    }
    counted.knots = {knot, knot + slope * sections[first].length};

    double previous = slope;  ///< Of the last section with beats.
    for (std::size_t i = first + 1; i < sections.size(); ++i) {
        const Section& section = sections[i];
        const double at = counted.knots.back();
        const Grid* own = section.kept ? nullptr : gridOf(section);
        if (own == nullptr) {
            const double end = at + section.length * slopeOf(section.tempo);
            // The last one keeps its tempo; another one ends on a beat.
            counted.knots.push_back(i + 1 < sections.size() ? reference.nearestBeat(end) : end);
            continue;
        }
        // The power of two that keeps the tempo nearest to that of the section before, else nearest to 100%.
        const double beat = reference.timeOf(reference.countAt(at) + 1.0) - reference.timeOf(reference.countAt(at));
        double ratio = std::exp2(std::round(std::log2(own->period * previous / beat)));
        double guess = ratio * beat / own->period;
        if (guess > kAsRecorded / kSlowest || guess < kAsRecorded / kFastest) {
            ratio = std::exp2(std::round(std::log2(own->period / beat)));
            guess = ratio * beat / own->period;
        }
        const double onBeat = std::round(reference.countAt(at + onLine(*own, own->beats.front()) * guess));
        counted.points[i] = pointsOf(*own, reference, onBeat, ratio);
        previous = slopeFrom(at, counted.points[i], guess);
        counted.knots.push_back(at + previous * section.length);
        counted.last = i;
    }
    counted.knots.resize(counted.last - first + 2);
    return counted;
}

/// All knots at once: the least squares of the distances of all beats from their places, on a line bent at the knots.
void fit(std::span<const Section> sections, Counted& counted) {
    const std::size_t size = counted.knots.size();
    // The normal equations have three diagonals.
    std::vector<double> diagonal(size, kHold);
    std::vector<double> beside(size, 0.0);
    std::vector<double> right(size);
    for (std::size_t k = 0; k < size; ++k) {
        right[k] = kHold * counted.knots[k];
    }
    for (std::size_t i = counted.first; i <= counted.last; ++i) {
        const std::size_t k = i - counted.first;
        for (const Point& point : counted.points[i]) {
            const double share = point.fitted / sections[i].length;
            diagonal[k] += (1.0 - share) * (1.0 - share);
            diagonal[k + 1] += share * share;
            beside[k] += share * (1.0 - share);
            right[k] += (1.0 - share) * point.target;
            right[k + 1] += share * point.target;
        }
    }
    for (std::size_t k = 1; k < size; ++k) {
        const double factor = beside[k - 1] / diagonal[k - 1];
        diagonal[k] -= factor * beside[k - 1];
        right[k] -= factor * right[k - 1];
    }
    counted.knots[size - 1] = right[size - 1] / diagonal[size - 1];
    for (std::size_t k = size - 1; k-- > 0;) {
        counted.knots[k] = (right[k] - beside[k] * counted.knots[k + 1]) / diagonal[k];
    }
}

/// The tempos, rounded one after the other, each from where the last one really ends. Empty: one is out of range.
[[nodiscard]] std::optional<std::vector<std::uint32_t>> temposOf(const ReferenceTime& reference,
                                                                 std::span<const Section> sections,
                                                                 const Counted& counted, double start) {
    std::vector<std::uint32_t> tempos;
    double at = start;
    for (std::size_t i = 0; i < sections.size(); ++i) {
        const Section& section = sections[i];
        std::uint32_t tempo = section.tempo;
        const bool followed = i + 1 < sections.size();
        const bool ownBeats = !section.kept && gridOf(section) != nullptr;
        if (i >= counted.first && (ownBeats || followed)) {
            const double end = i <= counted.last ? counted.knots[i - counted.first + 1]
                                                 : reference.nearestBeat(at + section.length * slopeOf(section.tempo));
            const double hundredths = std::round(kAsRecorded * section.length / (end - at));
            if (!(end > at) || hundredths < kSlowest || hundredths > kFastest) {
                return std::nullopt;
            }
            tempo = static_cast<std::uint32_t>(hundredths);
        }
        tempos.push_back(tempo);
        at += section.length * slopeOf(tempo);
    }
    return tempos;
}

[[nodiscard]] std::vector<double> apartOf(std::span<const Section> sections, const Counted& counted,
                                          const std::vector<std::uint32_t>& tempos, double start) {
    std::vector<double> apart(sections.size(), 0.0);
    double at = start;
    for (std::size_t i = 0; i < sections.size(); ++i) {
        for (const Point& point : counted.points[i]) {
            apart[i] = std::max(apart[i], std::fabs(at + point.beat * slopeOf(tempos[i]) - point.target));
        }
        at += sections[i].length * slopeOf(tempos[i]);
    }
    return apart;
}

/// Whether `tempos` and `start` leave every section about where it is heard now.
[[nodiscard]] bool asNow(std::span<const Section> sections, double now, const std::vector<std::uint32_t>& tempos,
                         double start) {
    if (now < 0.0 || std::fabs(start - now) > kSamePlace) {
        return false;
    }
    for (std::size_t i = 0; i < sections.size(); ++i) {
        const long long change = static_cast<long long>(tempos[i]) - static_cast<long long>(sections[i].tempo);
        start += sections[i].length * slopeOf(tempos[i]);
        now += sections[i].length * slopeOf(sections[i].tempo);
        if (std::llabs(change) > kSameTempo || std::fabs(start - now) > kSamePlace) {
            return false;
        }
    }
    return true;
}

}  // namespace

std::optional<MatchedSections> matchSections(const Placed& reference, std::span<const Section> sections, double start) {
    check(sections);
    const std::size_t first = anchorOf(sections);
    if (first == sections.size()) {
        return std::nullopt;
    }
    double before = 0.0;  ///< How long the sections before the anchor are heard: they keep their tempo.
    for (std::size_t i = 0; i < first; ++i) {
        before += sections[i].length * slopeOf(sections[i].tempo);
    }
    // Onto whole beats of the reference: it may have a half step between them.
    const Beats beats{{*gridOf(sections[first])}};
    const std::optional<Matched> anchor =
        match(reference, {beats, sections[first].tempo, start + before}, /*trackFromMarks=*/true);
    if (!anchor.has_value()) {
        return std::nullopt;
    }
    const ReferenceTime theirs(reference.beats.grids[anchor->referenceGrid], reference);

    double later = 0.0;
    Counted counted = countFrom(theirs, sections, first, *anchor, later);
    fit(sections, counted);
    // Before 0:00: all go one beat later, until not.
    while (counted.knots.front() - before < -kSamePlace) {
        later += std::max(1.0, std::floor((before - counted.knots.front()) / theirs.period()));
        counted = countFrom(theirs, sections, first, *anchor, later);
        fit(sections, counted);
    }

    MatchedSections result;
    result.start = std::max(0.0, counted.knots.front() - before);
    std::optional<std::vector<std::uint32_t>> tempos = temposOf(theirs, sections, counted, result.start);
    if (!tempos.has_value()) {
        return std::nullopt;
    }
    result.tempos = std::move(*tempos);
    result.apart = apartOf(sections, counted, result.tempos, result.start);
    if (*std::max_element(result.apart.begin(), result.apart.end()) > kFarthest) {
        return std::nullopt;
    }
    // What the track has already is kept, so that a second match changes nothing.
    if (asNow(sections, start, result.tempos, result.start)) {
        result.start = start;
        for (std::size_t i = 0; i < sections.size(); ++i) {
            result.tempos[i] = sections[i].tempo;
        }
        result.apart = apartOf(sections, counted, result.tempos, result.start);
    }
    return result;
}

Beats asOne(std::span<const Section> sections) {
    check(sections);
    if (sections.size() == 1) {
        Beats beats = sections.front().beats;
        const double slope = slopeOf(sections.front().tempo);
        for (Grid& grid : beats.grids) {
            grid.first *= slope;
            grid.period *= slope;
            for (Beat& beat : grid.beats) {
                beat.time *= slope;
            }
        }
        return beats;
    }

    Grid one;
    double at = 0.0;
    double period = 0.0;  ///< Seconds heard of one count, in the last section with beats.
    for (const Section& section : sections) {
        const double slope = slopeOf(section.tempo);
        if (const Grid* grid = gridOf(section); grid != nullptr) {
            // A section counted twice as fast or as slow as the one before is counted as that one.
            const double own = grid->period * slope;
            const double ratio = period > 0.0 ? std::exp2(std::round(std::log2(own / period))) : 1.0;
            const double start = at + grid->beats.front().time * slope;
            double first = 0.0;  ///< The count of the first beat of this section.
            if (!one.beats.empty()) {
                const double unit = std::min(1.0, ratio);
                const double step = std::round((start - one.beats.back().time) / (period * unit)) * unit;
                first = one.beats.back().count + std::max(0.0, step);
            }
            for (const Beat& beat : grid->beats) {
                const Beat joined{at + beat.time * slope, first + (beat.count - grid->beats.front().count) * ratio};
                if (!one.beats.empty() && joined.count <= one.beats.back().count) {
                    // The beat at a split, which both sections have.
                    one.beats.back().time = 0.5 * (one.beats.back().time + joined.time);
                } else {
                    one.beats.push_back(joined);
                }
            }
            period = own / ratio;
        }
        at += section.length * slope;
    }
    if (one.beats.empty()) {
        return {};
    }
    const double counts = one.beats.back().count;
    one.period = counts > 0.0 ? (one.beats.back().time - one.beats.front().time) / counts : period;
    one.first = one.beats.front().time;
    one.strength = 1.0f;
    return Beats{{one}};
}

}  // namespace muffledduck::beat
