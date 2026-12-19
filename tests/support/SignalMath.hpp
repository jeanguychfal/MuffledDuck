#pragma once

#include <cmath>
#include <span>

namespace muffledduck::test {

/// Root-mean-square level of a signal.
[[nodiscard]] inline double rms(std::span<const float> samples) {
    if (samples.empty()) {
        return 0.0;
    }
    double sum = 0.0;
    for (const float s : samples) {
        sum += static_cast<double>(s) * static_cast<double>(s);
    }
    return std::sqrt(sum / static_cast<double>(samples.size()));
}

[[nodiscard]] inline float peak(std::span<const float> samples) {
    float result = 0.0f;
    for (const float s : samples) {
        result = std::fmax(result, std::fabs(s));
    }
    return result;
}

}  // namespace muffledduck::test
