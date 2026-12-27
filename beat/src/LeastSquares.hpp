#pragma once

#include <algorithm>
#include <cstddef>
#include <optional>
#include <span>
#include <vector>

namespace muffledduck::beat {

struct Line {
    double slope = 0;
    double at0 = 0;
};

/// The line through the points with the least weighted squares. Empty: all the weight is at one x.
[[nodiscard]] inline std::optional<Line> fitLine(std::span<const double> x, std::span<const double> y,
                                                 std::span<const double> weights) {
    double total = 0.0;
    double meanX = 0.0;
    double meanY = 0.0;
    for (std::size_t i = 0; i < x.size(); ++i) {
        total += weights[i];
        meanX += weights[i] * x[i];
        meanY += weights[i] * y[i];
    }
    if (total <= 0.0) {
        return std::nullopt;
    }
    meanX /= total;
    meanY /= total;
    double xx = 0.0;
    double xy = 0.0;
    for (std::size_t i = 0; i < x.size(); ++i) {
        xx += weights[i] * (x[i] - meanX) * (x[i] - meanX);
        xy += weights[i] * (x[i] - meanX) * (y[i] - meanY);
    }
    if (xx <= 1e-12) {
        return std::nullopt;
    }
    return Line{xy / xx, meanY - xy / xx * meanX};
}

/// The middle value; the mean of the two middle ones for an even number. `values` must not be empty.
[[nodiscard]] inline double median(std::vector<double> values) {
    const std::size_t middle = values.size() / 2;
    std::nth_element(values.begin(), values.begin() + static_cast<std::ptrdiff_t>(middle), values.end());
    const double upper = values[middle];
    if (values.size() % 2 == 1) {
        return upper;
    }
    return 0.5 * (upper + *std::max_element(values.begin(), values.begin() + static_cast<std::ptrdiff_t>(middle)));
}

}  // namespace muffledduck::beat
