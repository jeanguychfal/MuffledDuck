#pragma once

// Measures the pitch of a sound whose note is known, without the code under test (ADR 0013, Tests).

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <span>
#include <vector>

namespace muffledduck::test {

struct PitchReading {
    double seconds = 0.0;
    double midi = 0.0;  ///< For A4 = 440 Hz.
};

/// Every 5 ms from `from` to `to`: the lag near a multiple of the expected period (about 10 ms) with the best
/// normalized correlation over max(2 periods, 8 ms), with a parabola.
[[nodiscard]] inline std::vector<PitchReading> measurePitch(std::span<const float> samples, double sampleRate,
                                                            double expectedMidi, double from, double to) {
    const double period = sampleRate / (440.0 * std::pow(2.0, (expectedMidi - 69.0) / 12.0));
    const double multiple = std::max(1.0, std::round(0.010 * sampleRate / period));
    const double expected = multiple * period;
    const std::int64_t reach =
        std::max<std::int64_t>(2, static_cast<std::int64_t>(std::min(0.045 * expected, 0.45 * period)));
    const std::int64_t centre = std::llround(expected);
    const std::int64_t window = std::llround(std::max(2.0 * period, 0.008 * sampleRate));
    const std::int64_t size = static_cast<std::int64_t>(samples.size());

    std::vector<PitchReading> readings;
    std::vector<double> scores(static_cast<std::size_t>(2 * reach + 3));
    for (int step = 0; from + 0.005 * step <= to; ++step) {
        const double seconds = from + 0.005 * step;
        const std::int64_t first = std::llround(seconds * sampleRate) - (window + centre) / 2;
        if (first < 0 || first + window + centre + reach + 1 > size) {
            continue;
        }
        for (std::int64_t lag = centre - reach - 1; lag <= centre + reach + 1; ++lag) {
            double xy = 0.0;
            double xx = 0.0;
            double yy = 0.0;
            for (std::int64_t n = first; n < first + window; ++n) {
                const double x = samples[static_cast<std::size_t>(n)];
                const double y = samples[static_cast<std::size_t>(n + lag)];
                xy += x * y;
                xx += x * x;
                yy += y * y;
            }
            scores[static_cast<std::size_t>(lag - centre + reach + 1)] = xy / std::sqrt(xx * yy + 1e-18);
        }
        const std::size_t best =
            static_cast<std::size_t>(std::max_element(scores.begin() + 1, scores.end() - 1) - scores.begin());
        const double left = scores[best - 1];
        const double middle = scores[best];
        const double right = scores[best + 1];
        const double denominator = left - 2.0 * middle + right;
        const double offset = denominator < 0.0 ? std::clamp(0.5 * (left - right) / denominator, -0.5, 0.5) : 0.0;
        const double lag = static_cast<double>(centre - reach - 1 + static_cast<std::int64_t>(best)) + offset;
        readings.push_back({seconds, expectedMidi + 12.0 * std::log2(expected / lag)});
    }
    return readings;
}

/// The mean distance of the readings from the expected note, in cents. 1e9 when there is no reading.
[[nodiscard]] inline double meanCentsOff(std::span<const float> samples, double sampleRate, double expectedMidi,
                                         double from, double to) {
    const std::vector<PitchReading> readings = measurePitch(samples, sampleRate, expectedMidi, from, to);
    if (readings.empty()) {
        return 1e9;
    }
    double sum = 0.0;
    for (const PitchReading& reading : readings) {
        sum += 100.0 * (reading.midi - expectedMidi);
    }
    return sum / static_cast<double>(readings.size());
}

}  // namespace muffledduck::test
