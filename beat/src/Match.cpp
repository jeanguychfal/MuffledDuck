#include "muffledduck/beat/Match.hpp"

#include "LeastSquares.hpp"

#include <algorithm>
#include <cmath>
#include <complex>
#include <numbers>
#include <vector>

namespace muffledduck::beat {
namespace {

constexpr double kAsRecorded = 10000.0;  ///< 100%.
constexpr double kSlowest = 7000.0;
constexpr double kFastest = 15000.0;

// Step 1.
constexpr double kTempoWidth = 0.2;  ///< Octaves.
constexpr double kAsGood = 0.85;     ///< Of the best score.
constexpr double kSameAnswer = 0.01;

// Step 3.
constexpr double kLongestStep = 0.6;
constexpr float kStrongBetween = 0.8f;
constexpr std::size_t kFirstBeats = 17;

// Step 4.
constexpr int kRounds = 12;
constexpr double kNarrowest = 0.01;  ///< Seconds: of the weights.

// Steps 5 and 6.
constexpr double kTogether = 0.1;
constexpr double kTogetherShare = 0.5;
constexpr std::size_t kAveraged = 9;
constexpr double kFarthest = 0.3;
constexpr long long kSameTempo = 2;   ///< 0.02%.
constexpr double kSamePlace = 0.005;  ///< Seconds.

struct Candidate {
    double score = 0;
    double tempo = 0;  ///< 1 is as recorded.
    double count = 1;
    std::size_t referenceGrid = 0;
    std::size_t trackGrid = 0;
};

[[nodiscard]] double bestStrength(const Beats& beats) {
    double best = 0.0;
    for (const Grid& grid : beats.grids) {
        best = std::max(best, static_cast<double>(grid.strength));
    }
    return best;
}

[[nodiscard]] bool usable(const Grid& grid) { return grid.period > 0.0 && !grid.beats.empty(); }

/// Step 1. Empty: two answers about as good, or none.
[[nodiscard]] std::optional<Candidate> choose(const Placed& reference, const Placed& track) {
    const double referenceSpeed = reference.tempo / kAsRecorded;
    const double bestReference = bestStrength(reference.beats);
    const double bestTrack = bestStrength(track.beats);
    std::vector<Candidate> candidates;
    for (std::size_t r = 0; r < reference.beats.grids.size(); ++r) {
        for (std::size_t t = 0; t < track.beats.grids.size(); ++t) {
            const Grid& one = reference.beats.grids[r];
            const Grid& other = track.beats.grids[t];
            if (!usable(one) || !usable(other) || bestReference <= 0.0 || bestTrack <= 0.0) {
                continue;
            }
            const double ratio = other.period / (one.period / referenceSpeed);
            const double count = std::exp2(std::round(std::log2(ratio)));
            const double tempo = ratio / count;
            const double octaves = std::log2(tempo) / kTempoWidth;
            const double score =
                one.strength / bestReference * (other.strength / bestTrack) * std::exp(-0.5 * octaves * octaves);
            candidates.push_back({score, tempo, count, r, t});
        }
    }
    if (candidates.empty()) {
        return std::nullopt;
    }
    const Candidate best = *std::max_element(candidates.begin(), candidates.end(),
                                             [](const Candidate& a, const Candidate& b) { return a.score < b.score; });
    const bool another = std::any_of(candidates.begin(), candidates.end(), [&best](const Candidate& other) {
        return other.score > kAsGood * best.score && std::fabs(std::log(other.tempo / best.tempo)) > kSameAnswer;
    });
    if (another) {
        return std::nullopt;
    }
    return best;
}

/// The beats of the reference as heard: the count at a time and the time of a count, along its line outside them.
class ReferenceBeats {
public:
    ReferenceBeats(const Grid& grid, const Placed& placed) : m_period(grid.period * kAsRecorded / placed.tempo) {
        for (const Beat& beat : grid.beats) {
            m_times.push_back(placed.start + beat.time * kAsRecorded / placed.tempo);
            m_counts.push_back(beat.count);
        }
    }

    [[nodiscard]] double period() const noexcept { return m_period; }
    [[nodiscard]] double first() const noexcept { return m_times.front(); }
    [[nodiscard]] double last() const noexcept { return m_times.back(); }
    [[nodiscard]] double countAt(double time) const { return between(m_times, m_counts, time, 1.0 / m_period); }
    [[nodiscard]] double timeOf(double count) const { return between(m_counts, m_times, count, m_period); }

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

/// Step 3: half a step is the most that the place moves.
[[nodiscard]] double stepOf(const Grid& reference, const Grid& track, double referencePeriod, double trackPeriod) {
    double step = std::min(referencePeriod, trackPeriod);
    while (step > kLongestStep) {
        step /= 2.0;
    }
    if (std::max(reference.between, track.between) > kStrongBetween) {
        step /= 2.0;
    }
    return step;
}

/// How many beats of the reference to add to the count of each beat of the track, for the mean of the 17 from the
/// anchor on to go to the nearest step. `unit` is a step, in beats of the reference.
[[nodiscard]] double nearestStep(const std::vector<double>& offsets, std::size_t anchor, double unit) {
    const std::size_t end = std::min(offsets.size(), anchor + kFirstBeats);
    std::vector<double> near;
    std::complex<double> phase = 0.0;
    for (std::size_t i = anchor; i < end; ++i) {
        near.push_back(offsets[i] / unit);
        phase += std::polar(1.0, 2.0 * std::numbers::pi * near.back());
    }
    return std::round(median(near) - std::arg(phase) / (2.0 * std::numbers::pi)) * unit;
}

/// Step 4: the line from the sound times of the track to the times of the reference, less weight to those far off.
[[nodiscard]] std::optional<Line> fit(const std::vector<double>& times, const std::vector<double>& wanted, double tempo,
                                      double start) {
    Line line{1.0 / tempo, start};
    std::vector<double> weights(times.size(), 1.0);
    for (int round = 0; round < kRounds; ++round) {
        const std::optional<Line> fitted = fitLine(times, wanted, weights);
        if (!fitted.has_value() || fitted->slope <= 0.0) {
            return std::nullopt;
        }
        line = *fitted;
        std::vector<double> errors;
        for (std::size_t i = 0; i < times.size(); ++i) {
            errors.push_back(std::fabs(wanted[i] - (line.slope * times[i] + line.at0)));
        }
        const double width = std::max(kNarrowest, 1.5 * median(errors));
        for (std::size_t i = 0; i < times.size(); ++i) {
            const double x = errors[i] / width;
            weights[i] = 1.0 / ((1.0 + x * x) * (1.0 + x * x));
        }
    }

    // The tempo rounded to 0.01%, then the place kept right in the middle.
    double total = 0.0;
    double middle = 0.0;
    for (std::size_t i = 0; i < times.size(); ++i) {
        total += weights[i];
        middle += weights[i] * times[i];
    }
    middle /= total;
    const double slope = 1.0 / (std::round(kAsRecorded / line.slope) / kAsRecorded);
    return Line{slope, line.slope * middle + line.at0 - slope * middle};
}

/// Step 5. Empty: not sure; otherwise the largest distance, averaged over 9 beats.
[[nodiscard]] std::optional<double> apartOf(const std::vector<double>& errors) {
    std::size_t together = 0;
    for (const double error : errors) {
        together += std::fabs(error) < kTogether ? 1 : 0;
    }
    if (static_cast<double>(together) < kTogetherShare * static_cast<double>(errors.size())) {
        return std::nullopt;
    }
    // Averaged over 9, so that one wrong beat says nothing; the ends are repeated.
    const std::ptrdiff_t size = static_cast<std::ptrdiff_t>(errors.size());
    const std::ptrdiff_t half = errors.size() > kAveraged ? static_cast<std::ptrdiff_t>(kAveraged / 2) : 0;
    double apart = 0.0;
    for (std::ptrdiff_t i = 0; i < size; ++i) {
        double sum = 0.0;
        for (std::ptrdiff_t k = i - half; k <= i + half; ++k) {
            sum += errors[static_cast<std::size_t>(std::clamp<std::ptrdiff_t>(k, 0, size - 1))];
        }
        apart = std::max(apart, std::fabs(sum / static_cast<double>(2 * half + 1)));
    }
    if (apart > kFarthest) {
        return std::nullopt;
    }
    return apart;
}

}  // namespace

std::optional<Matched> match(const Placed& reference, const Placed& track) {
    const std::optional<Candidate> chosen = choose(reference, track);
    if (!chosen.has_value()) {
        return std::nullopt;
    }
    const Grid& grid = track.beats.grids[chosen->trackGrid];
    const Grid& referenceGrid = reference.beats.grids[chosen->referenceGrid];
    const ReferenceBeats theirs(referenceGrid, reference);
    const double tempo = chosen->tempo;
    const double step = stepOf(referenceGrid, grid, theirs.period(), grid.period / tempo);

    // Step 2: what the user placed is kept. The anchor stays where it is heard now.
    const double oldSpeed = track.tempo / kAsRecorded;
    std::size_t anchor = 0;
    for (std::size_t i = 0; i < grid.beats.size(); ++i) {
        const double at = track.start + grid.beats[i].time / oldSpeed;
        if (at >= theirs.first() - step && at <= theirs.last() + step) {
            anchor = i;
            break;
        }
    }
    const double anchorTime = grid.beats[anchor].time;
    const double anchorAt = track.start + anchorTime / oldSpeed;
    const double start = anchorAt - anchorTime / tempo;

    std::vector<double> times;
    std::vector<double> offsets;  ///< Beats of the reference, less the count of the track.
    for (const Beat& beat : grid.beats) {
        times.push_back(beat.time);
        offsets.push_back(theirs.countAt(start + beat.time / tempo) - beat.count * chosen->count);
    }
    const double unit = step / theirs.period();
    double shift = nearestStep(offsets, anchor, unit);

    // Steps 3 and 4, again with whole steps more while the track would start before 0:00.
    std::optional<Line> line;
    std::vector<double> wanted(times.size());
    for (;;) {
        for (std::size_t i = 0; i < times.size(); ++i) {
            wanted[i] = theirs.timeOf(shift + grid.beats[i].count * chosen->count);
        }
        line = fit(times, wanted, tempo, start);
        if (!line.has_value()) {
            return std::nullopt;
        }
        if (line->at0 >= -kSamePlace) {
            break;
        }
        shift += unit * std::max(1.0, std::floor(-line->at0 / step));
    }
    line->at0 = std::max(0.0, line->at0);

    std::vector<double> errors;
    for (std::size_t i = 0; i < times.size(); ++i) {
        errors.push_back(wanted[i] - (line->slope * times[i] + line->at0));
    }
    const std::optional<double> apart = apartOf(errors);
    const double hundredths = std::round(kAsRecorded / line->slope);
    if (!apart.has_value() || hundredths < kSlowest || hundredths > kFastest) {
        return std::nullopt;
    }

    Matched matched;
    matched.tempo = static_cast<std::uint32_t>(hundredths);
    matched.start = line->at0;
    matched.apart = *apart;
    matched.referenceGrid = chosen->referenceGrid;
    matched.trackGrid = chosen->trackGrid;
    matched.count = chosen->count;
    // Step 6: what the track has already is kept, so that a second match changes nothing.
    const bool sameTempo =
        std::llabs(static_cast<long long>(matched.tempo) - static_cast<long long>(track.tempo)) <= kSameTempo;
    const double anchorThen = matched.start + anchorTime * kAsRecorded / matched.tempo;
    if (sameTempo && std::fabs(anchorThen - anchorAt) <= kSamePlace && track.start >= 0.0) {
        matched.tempo = track.tempo;
        matched.start = track.start;
    }
    return matched;
}

}  // namespace muffledduck::beat
