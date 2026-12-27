#include "Repetition.hpp"

#include "muffledduck/beat/Rises.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>

namespace muffledduck::beat {
namespace {

constexpr double kRate = kRisesPerSecond;

// Step 1.
constexpr std::size_t kMeanHalf = kRisesPerSecond / 2;    ///< 1 s around.
constexpr std::size_t kHeightHalf = 4 * kRisesPerSecond;  ///< 8 s around.
constexpr double kWholeShare = 0.2;

// Step 2.
constexpr std::size_t kLongestLag = 6 * kRisesPerSecond + kRisesPerSecond / 5;  ///< 6.2 s.
constexpr std::size_t kMeanFrom = kRisesPerSecond / 5;                          ///< 0.2 s.
constexpr std::size_t kStretch = 20 * kRisesPerSecond;
constexpr double kShortest = 0.25 * kRate;
constexpr double kLongest = 1.5 * kRate;
constexpr double kStep = 1.004;
constexpr double kSlack = 0.012;
constexpr double kMultiples[] = {1.0, 0.7, 0.35, 0.7};  ///< Weights of 1, 2, 3 and 4 periods.
constexpr double kUsualBpm = 115.0;
constexpr double kBpmWidth = 0.85;  ///< Octaves.
constexpr double kApart = 0.05;
constexpr std::size_t kMost = 5;

/// sums[i] is the sum of the first i values of f.
template <typename Function>
[[nodiscard]] std::vector<double> runningSums(std::size_t size, Function f) {
    std::vector<double> sums(size + 1, 0.0);
    for (std::size_t i = 0; i < size; ++i) {
        sums[i + 1] = sums[i] + f(i);
    }
    return sums;
}

/// The mean of the values at most `half` away from i.
[[nodiscard]] double meanAround(const std::vector<double>& sums, std::size_t i, std::size_t half) {
    const std::size_t first = i > half ? i - half : 0;
    const std::size_t end = std::min(i + half + 1, sums.size() - 1);
    return (sums[end] - sums[first]) / static_cast<double>(end - first);
}

/// Of lags 0 to 6.2 s: less the mean from 0.2 s on, 1 at zero. Empty: too short, or flat.
[[nodiscard]] std::vector<double> autocorrelation(std::span<const float> o) {
    if (o.size() < kMeanFrom + 2) {
        return {};
    }
    const std::size_t longest = std::min(o.size() - 1, kLongestLag);
    std::vector<double> sums(longest + 1, 0.0);
    for (std::size_t first = 0; first < o.size(); first += kStretch / 2) {
        const std::size_t end = std::min(o.size(), first + kStretch);
        for (std::size_t lag = 0; lag <= longest; ++lag) {
            double sum = 0.0;
            for (std::size_t t = first; t + lag < end; ++t) {
                sum += static_cast<double>(o[t]) * o[t + lag];
            }
            sums[lag] += sum / static_cast<double>(end - first);
        }
        if (end == o.size()) {
            break;
        }
    }
    double mean = 0.0;
    for (std::size_t lag = kMeanFrom; lag <= longest; ++lag) {
        mean += sums[lag];
    }
    mean /= static_cast<double>(longest + 1 - kMeanFrom);
    const double atZero = sums[0] - mean;
    if (atZero <= 1e-9) {
        return {};
    }
    for (double& sum : sums) {
        sum = (sum - mean) / atZero;
    }
    return sums;
}

/// The largest value within 1.2% of `lag`.
[[nodiscard]] double near(const std::vector<double>& correlation, double lag) {
    const long middle = std::lround(lag);
    const long half = std::max(1L, std::lround(lag * kSlack));
    const long first = std::max(1L, middle - half);
    const long last = std::min(static_cast<long>(correlation.size()) - 1, middle + half);
    if (first > last) {
        return 0.0;
    }
    return *std::max_element(correlation.begin() + first, correlation.begin() + last + 1);
}

[[nodiscard]] double strengthOf(const std::vector<double>& correlation, double period) {
    const double longest = static_cast<double>(correlation.size() - 1);
    double sum = 0.0;
    double weights = 0.0;
    double multiple = 1.0;
    for (const double weight : kMultiples) {
        if (multiple * period <= longest) {
            sum += weight * near(correlation, multiple * period);
            weights += weight;
        }
        multiple += 1.0;
    }
    if (weights == 0.0) {
        return 0.0;
    }
    const double octaves = std::log2(60.0 * kRate / period / kUsualBpm) / kBpmWidth;
    return sum / weights * std::exp(-0.5 * octaves * octaves);
}

}  // namespace

std::vector<float> evenOut(std::span<const float> rises) {
    const std::size_t size = rises.size();
    std::vector<float> smooth(rises.begin(), rises.end());
    for (std::size_t t = 1; t + 1 < size; ++t) {
        smooth[t] = 0.25f * rises[t - 1] + 0.5f * rises[t] + 0.25f * rises[t + 1];
    }

    const std::vector<double> levels =
        runningSums(size, [&smooth](std::size_t t) { return static_cast<double>(smooth[t]); });
    std::vector<float> above(size);
    for (std::size_t t = 0; t < size; ++t) {
        above[t] = static_cast<float>(std::max(0.0, smooth[t] - meanAround(levels, t, kMeanHalf)));
    }

    const std::vector<double> squares =
        runningSums(size, [&above](std::size_t t) { return static_cast<double>(above[t]) * above[t]; });
    const double whole = size == 0 ? 0.0 : std::sqrt(squares[size] / static_cast<double>(size));
    std::vector<float> evened(size);
    for (std::size_t t = 0; t < size; ++t) {
        const double around = std::sqrt(std::max(0.0, meanAround(squares, t, kHeightHalf)));
        evened[t] = static_cast<float>(above[t] / (around + kWholeShare * whole + 1e-9));
    }
    return evened;
}

std::vector<Period> periodsOf(std::span<const float> evened) {
    const std::vector<double> correlation = autocorrelation(evened);
    if (correlation.empty()) {
        return {};
    }
    std::vector<Period> all;
    for (double period = kShortest; period <= kLongest; period *= kStep) {
        all.push_back({period, strengthOf(correlation, period)});
    }
    std::vector<Period> peaks;
    for (std::size_t i = 1; i + 1 < all.size(); ++i) {
        if (all[i].strength >= all[i - 1].strength && all[i].strength > all[i + 1].strength) {
            peaks.push_back(all[i]);
        }
    }
    std::stable_sort(peaks.begin(), peaks.end(),
                     [](const Period& a, const Period& b) { return a.strength > b.strength; });

    std::vector<Period> kept;
    for (const Period& peak : peaks) {
        const bool isNew = std::none_of(kept.begin(), kept.end(), [&peak](const Period& other) {
            return std::fabs(std::log(peak.values / other.values)) < kApart;
        });
        if (isNew && peak.strength > 0.0) {
            kept.push_back(peak);
        }
        if (kept.size() == kMost) {
            break;
        }
    }
    return kept;
}

}  // namespace muffledduck::beat
