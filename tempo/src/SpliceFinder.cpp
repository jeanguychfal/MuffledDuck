#include "SpliceFinder.hpp"

#include "PaddedSound.hpp"
#include "muffledduck/core/DotProduct.hpp"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <tuple>

namespace muffledduck::tempo {
namespace {

constexpr double kBoundSeconds = 0.0125;
constexpr double kLongestFadeSeconds = 0.030;
constexpr double kFadeShare = 0.45;  ///< Of the error allowed, that the sound may drift during a fade.
constexpr double kShortestSeconds = 0.004;
constexpr double kGapFades = 1.1;
constexpr double kStepSeconds = 0.010;
constexpr double kWindowSeconds = 0.024;
constexpr double kSearchSeconds = 4.0;
constexpr double kLevelSeconds = 2.0;
constexpr double kBeforeAttackSeconds = 0.002;
constexpr double kAfterAttackSeconds = 0.004;
constexpr double kBalanceCost = 0.5;
constexpr double kQuietCost = 0.1;
constexpr double kShortJumpCost = 0.05;
constexpr double kAttackCost = 4.0;
constexpr double kLateAttackCost = 2.0;
constexpr double kTiny = 1e-9;
/// Of a fade: no speed allowed is further from 100%. A piece of a few frames can be, by its rounding.
constexpr double kSteepest = 0.5;
/// What a speed that varies counts as for a late attack at least: at 100% the error does not move.
constexpr double kLeastLateSlope = 0.0025;
/// E * 80 = rate: 12.5 ms in whole numbers.
constexpr std::int64_t kBoundsInASecond = 80;
/// A product of whole numbers above this is worked out in floating point.
constexpr double kLargestProduct = 4e18;

}  // namespace

SpliceFinder::SpliceFinder(core::ISampleSource& sound, std::uint32_t sampleRate, Warp warp, std::uint64_t numResult)
    : m_sound(sound),
      m_reduced(sound, sampleRate),
      m_attacks(sound, sampleRate),
      m_sampleRate(sampleRate),
      m_numResult(static_cast<std::int64_t>(numResult)),
      m_warp(std::move(warp)),
      m_bound(kBoundSeconds * sampleRate) {
    double fade = kLongestFadeSeconds * sampleRate;
    // That of the steepest piece.
    for (const Warp::Piece& piece : m_warp.pieces()) {
        if (piece.num != piece.den) {
            const std::int64_t slope = std::abs(piece.num - piece.den);
            fade = std::min(fade,
                            std::max(kFadeShare * m_bound * static_cast<double>(piece.den) / static_cast<double>(slope),
                                     kFadeShare * m_bound / kSteepest));
        }
    }
    m_fade = roundToFrames(fade);
    m_gap = std::max<std::int64_t>(roundToFrames(kGapFades * static_cast<double>(m_fade)),
                                   roundToFrames(kShortestSeconds * sampleRate));
    m_step = roundToFrames(kStepSeconds * sampleRate);
    m_window = roundToFrames(kWindowSeconds * sampleRate / m_reduced.decimation());
    m_fullWindow = roundToFrames(kWindowSeconds * sampleRate);
}

double SpliceFinder::errorAt(std::int64_t shift, std::int64_t at) const noexcept {
    return static_cast<double>(m_sign) * m_warp.offset(shift, at);
}

std::pair<double, double> SpliceFinder::errorRange(std::int64_t shift, std::int64_t first,
                                                   std::int64_t last) const noexcept {
    // It changes evenly from one node to the next.
    const double atFirst = errorAt(shift, first);
    const double atLast = errorAt(shift, last);
    std::pair<double, double> range = std::minmax(atFirst, atLast);
    const std::vector<Warp::Piece>& pieces = m_warp.pieces();
    for (std::size_t i = m_warp.pieceAt(first) + 1; i < pieces.size() && pieces[i].heard < last; ++i) {
        const double there = errorAt(shift, pieces[i].heard);
        range.first = std::min(range.first, there);
        range.second = std::max(range.second, there);
    }
    return range;
}

SpliceFinder::Deadline SpliceFinder::deadlineAfter(const std::optional<Splice>& previous) noexcept {
    const std::int64_t shift = previous ? previous->shift : 0;
    const std::vector<Warp::Piece>& pieces = m_warp.pieces();
    Deadline deadline{m_numResult, 0};
    std::int64_t way = 0;
    for (std::size_t i = previous ? m_warp.pieceAt(static_cast<std::int64_t>(previous->at)) : 0; i < pieces.size();
         ++i) {
        const Warp::Piece& piece = pieces[i];
        const std::int64_t end = i + 1 < pieces.size() ? pieces[i + 1].heard : m_numResult;
        if (piece.num == piece.den) {
            continue;  // the error does not move
        }
        const std::int64_t pieceWay = piece.num > piece.den ? 1 : -1;
        if (pieceWay != way) {
            way = pieceWay;
            deadline.since = piece.heard;
        }
        // The last frame where the error is not below -E, in whole numbers: E * 80 = rate.
        const std::int64_t slope = std::abs(piece.num - piece.den);
        const std::int64_t room =
            kBoundsInASecond * way * (piece.heard + shift - piece.sound) + static_cast<std::int64_t>(m_sampleRate);
        const double product = static_cast<double>(room) * static_cast<double>(piece.den);
        const std::int64_t after =
            std::fabs(product) < kLargestProduct
                ? floorDivide(room * piece.den, kBoundsInASecond * slope)
                : static_cast<std::int64_t>(std::floor(product / static_cast<double>(kBoundsInASecond * slope)));
        if (piece.heard + after < end) {
            deadline.at = std::max(piece.heard, piece.heard + after);
            m_sign = way;
            break;
        }
    }
    return deadline;
}

std::optional<Splice> SpliceFinder::next(const std::optional<Splice>& previous) {
    const std::int64_t shift = previous ? previous->shift : 0;
    const std::int64_t start = previous ? static_cast<std::int64_t>(previous->at) + m_fade / 2 + m_gap : m_gap;
    const Deadline deadline = deadlineAfter(previous);
    if (deadline.at >= m_numResult) {
        return std::nullopt;
    }
    const std::int64_t last = std::max(deadline.at, start);
    if (last >= m_numResult) {
        return std::nullopt;
    }
    // Places are tried only since the speed last crossed 100%.
    const std::int64_t from =
        std::max({start, std::min(deadline.since, last), last - roundToFrames(kSearchSeconds * m_sampleRate)});
    std::optional<Candidate> best = search(from, last, shift);
    if (best) {
        return refine(*best, shift);
    }
    Candidate fallback;
    fallback.at = last;
    fallback.jump = roundToFrames(m_bound);
    fallback.lowest = fallback.jump;
    fallback.highest = fallback.jump;
    return refine(fallback, shift);
}

std::optional<SpliceFinder::Candidate> SpliceFinder::search(std::int64_t from, std::int64_t last, std::int64_t shift) {
    const std::int64_t decimation = m_reduced.decimation();
    // The longest jump is where the error is the smallest, and a window reaches half its length further.
    const std::int64_t longest = roundToFrames(std::max(0.0, m_bound - errorRange(shift, from, last).first));
    const std::int64_t reach = longest / decimation + m_window + 2;
    const std::int64_t level = roundToFrames(kLevelSeconds * m_sampleRate / static_cast<double>(decimation));
    const std::int64_t levelEnd = std::max<std::int64_t>(0, floorDivide(last + shift, decimation));
    const std::int64_t first =
        std::min(floorDivide(from + shift, decimation) - reach, std::max<std::int64_t>(0, levelEnd - level));
    const std::int64_t end = std::max(floorDivide(last + shift, decimation) + reach, levelEnd);
    m_samples = m_reduced.range(first, end);
    m_samplesFirst = first;
    m_energies.assign(static_cast<std::size_t>(end - first), -1.0);
    m_attacks.from(from + shift - roundToFrames(0.1 * m_sampleRate));

    const double levelMean = levelBefore(last, shift);
    std::optional<Candidate> best;
    for (std::int64_t at = from; at <= last; at += m_step) {
        searchAt(at, shift, levelMean, best);
    }
    return best;
}

/// The mean square of the reduced sound over the 2 s before the deadline.
double SpliceFinder::levelBefore(std::int64_t deadline, std::int64_t shift) {
    const std::int64_t decimation = m_reduced.decimation();
    const std::int64_t length = roundToFrames(kLevelSeconds * m_sampleRate / static_cast<double>(decimation));
    const std::int64_t end = std::max<std::int64_t>(0, floorDivide(deadline + shift, decimation));
    const std::int64_t first = std::max<std::int64_t>(0, end - length);
    double sum = 0.0;
    for (std::int64_t k = first; k < end; ++k) {
        const double sample = m_samples[k - m_samplesFirst];
        sum += sample * sample;
    }
    return end > first ? sum / static_cast<double>(end - first) : 0.0;
}

double SpliceFinder::windowEnergy(std::int64_t start) {
    double& energy = m_energies[static_cast<std::size_t>(start - m_samplesFirst)];
    if (energy < 0.0) {
        const float* samples = m_samples + (start - m_samplesFirst);
        energy = core::dotProduct(samples, samples, static_cast<std::size_t>(m_window));
    }
    return energy;
}

void SpliceFinder::searchAt(std::int64_t at, std::int64_t shift, double levelMean, std::optional<Candidate>& best) {
    const std::int64_t decimation = m_reduced.decimation();
    const double error = errorAt(shift, at);
    const double nextStart = static_cast<double>(m_fade) * 0.5 + static_cast<double>(m_gap);
    // The smallest and the largest error that the jump has to keep within the bound.
    double least = error - std::fabs(m_warp.slopeAt(at)) * nextStart;
    double most = error;
    // The speed changes before the next splice is possible: all errors up to there bound the jump.
    const std::int64_t next = at + static_cast<std::int64_t>(std::ceil(nextStart));
    if (m_warp.pieceAt(next) != m_warp.pieceAt(at)) {
        std::tie(least, most) = errorRange(shift, at, next);
    }
    Candidate candidate;
    candidate.at = at;
    candidate.lowest =
        static_cast<std::int64_t>(std::ceil(std::max(kShortestSeconds * m_sampleRate, -m_bound - least)));
    candidate.highest = static_cast<std::int64_t>(std::floor(m_bound - most));
    const std::int64_t shortest = (candidate.lowest + decimation - 1) / decimation;
    const std::int64_t longest = floorDivide(candidate.highest, decimation);
    if (shortest > longest) {
        return;
    }

    const std::int64_t source = at + shift;
    const std::int64_t from = floorDivide(source, decimation) - m_window / 2;
    const std::size_t window = static_cast<std::size_t>(m_window);
    const float* left = m_samples + (from - m_samplesFirst);
    const double leftEnergy = windowEnergy(from);
    const double level = std::min(1.0, std::sqrt(leftEnergy / static_cast<double>(m_window) / (levelMean + kTiny)));

    for (std::int64_t jump = shortest; jump <= longest; ++jump) {
        const std::int64_t to = from + m_sign * jump;
        const double rightEnergy = windowEnergy(to);
        const double product = core::dotProduct(left, m_samples + (to - m_samplesFirst), window);
        const double alike = (product + kTiny) / std::sqrt((leftEnergy + kTiny) * (rightEnergy + kTiny));
        const double unbalance = std::fabs(leftEnergy - rightEnergy) / (leftEnergy + rightEnergy + kTiny);
        candidate.jump = jump * decimation;
        candidate.cost = (1.0 - alike + kBalanceCost * unbalance) * (kQuietCost + level) +
                         kShortJumpCost * (m_bound - error - static_cast<double>(candidate.jump)) / (2.0 * m_bound);
        if (best && candidate.cost >= best->cost) {
            continue;
        }
        candidate.cost += attackCost(candidate, shift, error);
        if (!best || candidate.cost < best->cost) {
            best = candidate;
        }
    }
}

/// What a jump costs because of the attacks: much for one that is lost or doubled, and some for one that comes late.
double SpliceFinder::attackCost(const Candidate& candidate, std::int64_t shift, double error) {
    const std::int64_t a = candidate.at + shift;
    const std::int64_t b = a + m_sign * candidate.jump;
    const std::int64_t first = std::min(a, b) - m_fade / 2 - roundToFrames(kBeforeAttackSeconds * m_sampleRate);
    const std::int64_t last = std::max(a, b) + m_fade / 2 + roundToFrames(kAfterAttackSeconds * m_sampleRate);
    double cost = m_attacks.anyIn(first, last) ? kAttackCost : 0.0;

    const std::int64_t newShift = shift + m_sign * candidate.jump;
    const double speed = std::fabs(m_warp.slopeAt(candidate.at));
    const double slope = m_warp.pieces().size() == 1 ? speed : std::max(kLeastLateSlope, speed);
    const double jumped = error + static_cast<double>(candidate.jump);
    // An attack after this frame is heard when the error is -E or below.
    const std::int64_t limit =
        candidate.at + newShift + static_cast<std::int64_t>(std::floor((jumped + m_bound) / slope));
    const std::optional<std::int64_t> attack = m_attacks.firstAfter(last, limit);
    if (attack) {
        const double late = jumped - slope * static_cast<double>(*attack - newShift - candidate.at);
        if (late > -m_bound) {
            cost += kLateAttackCost * (late / m_bound) * (late / m_bound);
        }
    }
    return cost;
}

float SpliceFinder::matchOf(const float* a, const float* b) const noexcept {
    const std::size_t size = static_cast<std::size_t>(m_fullWindow);
    const double product = core::dotProduct(a, b, size);
    const double energies = (static_cast<double>(core::dotProduct(a, a, size)) + kTiny) *
                            (static_cast<double>(core::dotProduct(b, b, size)) + kTiny);
    return static_cast<float>((product + kTiny) / std::sqrt(energies));
}

Splice SpliceFinder::refine(const Candidate& candidate, std::int64_t shift) {
    const std::int64_t decimation = m_reduced.decimation();
    const std::int64_t shortest = std::max(candidate.lowest, candidate.jump - decimation);
    const std::int64_t longest = std::max(shortest, std::min(candidate.highest, candidate.jump + decimation));
    const std::int64_t from = candidate.at + shift - m_fullWindow / 2;

    m_from.resize(static_cast<std::size_t>(m_fullWindow));
    readPadded(m_sound, from, m_from);
    const std::int64_t toFirst = from + std::min(m_sign * shortest, m_sign * longest);
    m_to.resize(static_cast<std::size_t>(m_fullWindow + longest - shortest));
    readPadded(m_sound, toFirst, m_to);

    std::int64_t bestJump = shortest;
    float bestMatch = -2.0f;
    for (std::int64_t jump = shortest; jump <= longest; ++jump) {
        const float match = matchOf(m_from.data(), m_to.data() + (from + m_sign * jump - toFirst));
        if (match > bestMatch) {
            bestMatch = match;
            bestJump = jump;
        }
    }
    return {static_cast<std::uint64_t>(candidate.at), shift + m_sign * bestJump, std::clamp(bestMatch, 0.0f, 1.0f)};
}

}  // namespace muffledduck::tempo
