#include "muffledduck/edit/LoudnessMeter.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <numbers>
#include <span>
#include <stdexcept>

namespace muffledduck::edit {
namespace {

constexpr std::size_t kReadFrames = 65536;
constexpr std::uint32_t kMinSampleRate = 8000;  // under 3364 Hz the shelf would be above half the rate
constexpr double kTinyState = 1e-30;            // 600 dB under full scale

/// A second order filter (direct form II transposed), with a0 = 1.
struct Biquad {
    double b0 = 1.0;
    double b1 = 0.0;
    double b2 = 0.0;
    double a1 = 0.0;
    double a2 = 0.0;
    double state1 = 0.0;
    double state2 = 0.0;

    [[nodiscard]] double process(double in) noexcept {
        const double out = b0 * in + state1;
        state1 = b1 * in - a1 * out + state2;
        state2 = b2 * in - a2 * out;
        return out;
    }

    /// Sets tiny states to 0. In exact silence they would die away into subnormal numbers, which are many times slower
    /// to work with.
    void flushTinyStates() noexcept {
        if (std::abs(state1) < kTinyState) {
            state1 = 0.0;
        }
        if (std::abs(state2) < kTinyState) {
            state2 = 0.0;
        }
    }
};

// The two filters of the K-weighting of ITU-R BS.1770, worked out for the rate of the sound (ADR 0017).

[[nodiscard]] Biquad shelf(double sampleRate) noexcept {
    constexpr double kHz = 1681.974;
    constexpr double kQ = 0.7071752;
    constexpr double kDb = 3.999844;
    const double k = std::tan(std::numbers::pi * kHz / sampleRate);
    const double v = std::pow(10.0, kDb / 20.0);
    const double b = std::pow(v, 0.4996668);
    const double a0 = 1.0 + k / kQ + k * k;
    return {(v + b * k / kQ + k * k) / a0, 2.0 * (k * k - v) / a0, (v - b * k / kQ + k * k) / a0,
            2.0 * (k * k - 1.0) / a0, (1.0 - k / kQ + k * k) / a0};
}

[[nodiscard]] Biquad highPass(double sampleRate) noexcept {
    constexpr double kHz = 38.13547;
    constexpr double kQ = 0.5003270;
    const double k = std::tan(std::numbers::pi * kHz / sampleRate);
    const double a0 = 1.0 + k / kQ + k * k;
    return {1.0, -2.0, 1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / kQ + k * k) / a0};  // b is not divided
}

}  // namespace

std::vector<float> loudnessOf(core::ISampleSource& sound, std::uint32_t sampleRate) {
    if (sampleRate < kMinSampleRate) {
        throw std::invalid_argument("sample rate too low");
    }
    const std::size_t blockFrames = (sampleRate + 50u) / 100u;  // 10 ms, to the nearest frame
    const std::uint64_t numFrames = sound.numFrames();
    std::vector<float> powers;
    powers.reserve(static_cast<std::size_t>(numFrames / blockFrames + (numFrames % blockFrames != 0 ? 1 : 0)));

    Biquad first = shelf(sampleRate);
    Biquad second = highPass(sampleRate);
    // Whole blocks only, so that no block of 10 ms is split between two reads.
    std::vector<float> samples(blockFrames * std::max<std::size_t>(1, kReadFrames / blockFrames));
    for (std::uint64_t at = 0; at < numFrames; at += samples.size()) {
        const std::size_t count = static_cast<std::size_t>(std::min<std::uint64_t>(samples.size(), numFrames - at));
        const std::span<float> read = std::span<float>(samples).first(count);
        sound.read(at, read);
        for (std::size_t block = 0; block < count; block += blockFrames) {
            const std::span<float> frames = read.subspan(block, std::min(blockFrames, count - block));
            double sum = 0.0;
            for (const float sample : frames) {
                const double weighted = second.process(first.process(static_cast<double>(sample)));
                sum += weighted * weighted;
            }
            first.flushTinyStates();
            second.flushTinyStates();
            powers.push_back(static_cast<float>(sum / static_cast<double>(frames.size())));
        }
    }
    return powers;
}

}  // namespace muffledduck::edit
