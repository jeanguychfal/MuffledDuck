#include "muffledduck/beat/Sections.hpp"

#include "LeastSquares.hpp"
#include "ReferenceBeats.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdlib>
#include <stdexcept>

namespace muffledduck::beat {
namespace {

constexpr double kSlowest = 7000.0;
constexpr double kFastest = 15000.0;
constexpr double kHold = 1e-3;          ///< Of a knot to where it was before the fit, against 1 for a beat.
constexpr double kFarthest = 0.3;       ///< Seconds: a mark that stays farther from its place means "not sure",
constexpr double kFarthestShare = 0.5;  ///< as does one over this share of a beat from it.
constexpr long long kSameTempo = 2;     ///< 0.02%.
constexpr double kSamePlace = 0.005;    ///< Seconds.
constexpr double kNoSpread = 1e-12;     ///< Squared seconds: the beats are all at one place.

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
[[nodiscard]] std::vector<Point> pointsOf(const Grid& grid, const ReferenceBeats& reference, double first,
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

/// Where a section may begin after one with beats: whole steps from the last beat of that one. A step is one beat of
/// the reference, or one beat of that section if it is counted faster.
struct Steps {
    double from = 0;  ///< Its last count.
    double step = 1;  ///< In beats of the reference.

    /// The count on a step that is nearest to the time `time`.
    [[nodiscard]] double nearest(const ReferenceBeats& reference, double time) const {
        return from + std::round((reference.countAt(time) - from) / step) * step;
    }
};

/// The steps after a section of `grid` that starts on the count `first`, `ratio` beats of the reference for one.
[[nodiscard]] Steps stepsAfter(const Grid& grid, double first, double ratio) {
    return {first + (grid.beats.back().count - grid.beats.front().count) * ratio, std::min(1.0, ratio)};
}

/// The beats of every section, counted on the reference, and the places where the sections start and end. A "knot" is
/// the time on the time line of the start of a section, which is the end of the one before.
struct Counted {
    std::size_t first = 0;  ///< The anchor.
    std::size_t last = 0;   ///< The last section with beats to match.
    std::vector<std::vector<Point>> points;
    Steps steps;                ///< After `last`.
    std::vector<double> knots;  ///< From that of `first` to the end of `last`.
};

/// The anchor where `match` puts it, then forward, one section after the other (ADR 0023, Match).
/// `later`: whole beats of the reference to add to every count.
[[nodiscard]] Counted countFrom(const ReferenceBeats& reference, std::span<const Section> sections, std::size_t first,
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
    counted.steps = stepsAfter(grid, count, anchor.count);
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
            // The last one keeps its tempo; another one ends on a step.
            counted.knots.push_back(i + 1 < sections.size() ? reference.timeOf(counted.steps.nearest(reference, end))
                                                            : end);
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
        // The count goes on.
        const double onStep = counted.steps.nearest(reference, at + onLine(*own, own->beats.front()) * guess);
        counted.points[i] = pointsOf(*own, reference, onStep, ratio);
        counted.steps = stepsAfter(*own, onStep, ratio);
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
[[nodiscard]] std::optional<std::vector<std::uint32_t>> temposOf(const ReferenceBeats& reference,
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
            const double end =
                i <= counted.last
                    ? counted.knots[i - counted.first + 1]
                    : reference.timeOf(counted.steps.nearest(reference, at + section.length * slopeOf(section.tempo)));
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

/// Whether a mark stays too far from its place: over half a beat, of the reference or of its own section, whichever is
/// shorter as heard, or over 0.3 s.
[[nodiscard]] bool tooFar(const ReferenceBeats& reference, std::span<const Section> sections,
                          const MatchedSections& matched) {
    for (std::size_t i = 0; i < sections.size(); ++i) {
        const Grid* grid = gridOf(sections[i]);
        if (grid == nullptr) {
            continue;
        }
        const double beat = std::min(reference.period(), grid->period * slopeOf(matched.tempos[i]));
        if (matched.apart[i] > std::min(kFarthest, kFarthestShare * beat)) {
            return true;
        }
    }
    return false;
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
    const ReferenceBeats theirs(reference.beats.grids[anchor->referenceGrid], reference);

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
    if (tooFar(theirs, sections, result)) {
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
