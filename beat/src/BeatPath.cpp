#include "BeatPath.hpp"

#include "muffledduck/beat/Rises.hpp"

#include <algorithm>
#include <cmath>

namespace muffledduck::beat {
namespace {

constexpr double kShortestStep = 0.7;  ///< Of the period.
constexpr double kLongestStep = 1.4;
constexpr double kTightness = 100.0;  ///< Low enough to follow a player who wavers (ADR 0024).
constexpr double kSmoothing = 1.0 / 32.0;  ///< Sigma, of the period.

constexpr std::size_t kNear = 7;     ///< 35 ms.
constexpr std::size_t kBefore = 10;  ///< 50 ms.
constexpr float kShare = 0.25f;
constexpr float kClearHeight = 0.7f;
constexpr float kClearRise = 4.0f;
constexpr std::size_t kRiseNear = 3;
constexpr std::size_t kBetweenNear = 6;  ///< 30 ms.

[[nodiscard]] float largestNear(std::span<const float> values, std::size_t at, std::size_t half) {
    const std::size_t first = at > half ? at - half : 0;
    const std::size_t end = std::min(values.size(), at + half + 1);
    return *std::max_element(values.begin() + static_cast<std::ptrdiff_t>(first),
                             values.begin() + static_cast<std::ptrdiff_t>(end));
}

/// Smoothed by a Gaussian of period / 32, and divided by its own RMS.
[[nodiscard]] std::vector<double> gains(std::span<const float> evened, double period) {
    const double sigma = period * kSmoothing;
    const std::ptrdiff_t half = std::max<std::ptrdiff_t>(1, static_cast<std::ptrdiff_t>(2.0 * sigma));
    std::vector<double> weights;
    for (std::ptrdiff_t i = -half; i <= half; ++i) {
        const double x = static_cast<double>(i) / sigma;
        weights.push_back(std::exp(-0.5 * x * x));
    }
    const std::ptrdiff_t size = static_cast<std::ptrdiff_t>(evened.size());
    std::vector<double> smooth(evened.size(), 0.0);
    double squares = 0.0;
    for (std::ptrdiff_t t = 0; t < size; ++t) {
        double sum = 0.0;
        for (std::ptrdiff_t i = std::max(-half, -t); i <= std::min(half, size - 1 - t); ++i) {
            sum += weights[static_cast<std::size_t>(i + half)] * evened[static_cast<std::size_t>(t + i)];
        }
        smooth[static_cast<std::size_t>(t)] = sum;
        squares += sum * sum;
    }
    const double rms = std::sqrt(squares / static_cast<double>(evened.size())) + 1e-9;
    for (double& value : smooth) {
        value /= rms;
    }
    return smooth;
}

}  // namespace

std::vector<std::size_t> bestPath(std::span<const float> evened, double period) {
    if (evened.empty()) {
        return {};
    }
    const std::vector<double> gain = gains(evened, period);
    const std::size_t shortest = static_cast<std::size_t>(period * kShortestStep);
    const std::size_t longest = static_cast<std::size_t>(period * kLongestStep);
    std::vector<double> costs(longest + 1, 0.0);
    for (std::size_t step = shortest; step <= longest; ++step) {
        const double octaves = std::log2(static_cast<double>(step) / period);
        costs[step] = kTightness * octaves * octaves;
    }

    const std::size_t size = evened.size();
    std::vector<double> score(size, 0.0);
    std::vector<std::size_t> back(size, size);  ///< size: the path begins here.
    for (std::size_t t = 0; t < size; ++t) {
        double best = 0.0;
        for (std::size_t step = shortest; step <= longest && step <= t; ++step) {
            const double value = score[t - step] - costs[step];
            if (value > best) {
                best = value;
                back[t] = t - step;
            }
        }
        score[t] = gain[t] + best;
    }

    const std::size_t last = size > longest ? size - longest : 0;
    const std::size_t end = static_cast<std::size_t>(
        std::max_element(score.begin() + static_cast<std::ptrdiff_t>(last), score.end()) - score.begin());
    std::vector<std::size_t> path;
    for (std::size_t t = end; t < size; t = back[t]) {
        path.push_back(t);
    }
    std::reverse(path.begin(), path.end());
    return path;
}

PathBeat beatAt(std::span<const float> rises, std::span<const float> evened, std::size_t at) {
    const std::size_t first = at > kNear ? at - kNear : 0;
    const std::size_t end = std::min(evened.size(), at + kNear + 1);
    std::size_t peak = at;
    for (std::size_t t = first; t < end; ++t) {
        if (evened[t] > evened[peak]) {
            peak = t;
        }
    }

    const float quarter = kShare * evened[peak];
    std::size_t start = peak;
    while (start > 0 && peak - start < kBefore && evened[start - 1] >= quarter) {
        --start;
    }
    double position = static_cast<double>(start);
    if (start > 0 && evened[start] > evened[start - 1] && evened[start - 1] < quarter) {
        position -= static_cast<double>((evened[start] - quarter) / (evened[start] - evened[start - 1]));
    }

    PathBeat beat;
    beat.time = position / kRisesPerSecond;
    beat.clear = evened[peak] >= kClearHeight && largestNear(rises, peak, kRiseNear) >= kClearRise;
    return beat;
}

double betweenOf(std::span<const float> evened, const std::vector<std::size_t>& path) {
    double on = 0.0;
    double between = 0.0;
    for (std::size_t i = 0; i + 1 < path.size(); ++i) {
        on += largestNear(evened, path[i], kBetweenNear);
        between += largestNear(evened, (path[i] + path[i + 1]) / 2, kBetweenNear);
    }
    return on > 0.0 ? between / on : 0.0;
}

}  // namespace muffledduck::beat
