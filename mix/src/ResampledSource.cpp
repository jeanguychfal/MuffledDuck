#include "muffledduck/mix/ResampledSource.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <numbers>
#include <numeric>
#include <stdexcept>
#include <utility>

namespace muffledduck::mix {

namespace {

// A windowed sinc of kNumPoints input frames around each output frame (ADR 0011).
constexpr std::size_t kNumPoints = 32;
constexpr std::size_t kNumSums = 8;
constexpr std::size_t kPointsBefore = kNumPoints / 2 - 1;  // before the input frame at or before the output frame
constexpr std::uint64_t kMaxRows = 4096;
constexpr double kCutoff = 0.95;  // of the input's highest frequency
constexpr double kKaiserBeta = 8.0;

/// The modified Bessel function of the first kind, order 0. Not every standard library has std::cyl_bessel_i.
double besselI0(double x) {
    double sum = 1.0;
    double term = 1.0;
    for (int k = 1; term > sum * 1e-17; ++k) {
        const double factor = x / (2.0 * k);
        term *= factor * factor;
        sum += term;
    }
    return sum;
}

double sinc(double x) {
    if (x == 0.0) {
        return 1.0;
    }
    return std::sin(std::numbers::pi * x) / (std::numbers::pi * x);
}

/// The weight of an input frame at `distance` frames from the output frame.
double weight(double distance) {
    const double relative = distance / (kNumPoints / 2.0);
    const double window = besselI0(kKaiserBeta * std::sqrt(std::max(0.0, 1.0 - relative * relative)));
    return sinc(kCutoff * distance) * window;  // the constant factor of the window goes with the division by the sum
}

}  // namespace

ResampledSource::ResampledSource(std::unique_ptr<core::ISampleSource> sound, std::uint32_t fromRate,
                                 std::uint32_t toRate)
    : m_sound(std::move(sound)) {
    if (!m_sound || fromRate == 0 || toRate == 0 || toRate < fromRate) {
        throw std::invalid_argument("ResampledSource needs a sound and rates with 0 < fromRate <= toRate");
    }
    const std::uint32_t divisor = std::gcd(fromRate, toRate);
    m_step = fromRate / divisor;
    m_divisor = toRate / divisor;
    m_numRows = std::min(m_divisor, kMaxRows);

    m_table.resize(static_cast<std::size_t>(m_numRows) * kNumPoints);
    for (std::size_t row = 0; row < m_numRows; ++row) {
        const double fraction = static_cast<double>(row) / static_cast<double>(m_numRows);
        std::array<double, kNumPoints> weights{};
        for (std::size_t i = 0; i < kNumPoints; ++i) {
            weights[i] = weight(static_cast<double>(i) - static_cast<double>(kPointsBefore) - fraction);
        }
        const double sum = std::accumulate(weights.begin(), weights.end(), 0.0);
        for (std::size_t i = 0; i < kNumPoints; ++i) {
            m_table[row * kNumPoints + i] = static_cast<float>(weights[i] / sum);
        }
    }
}

std::uint64_t ResampledSource::numFrames() const noexcept {
    return (m_sound->numFrames() * m_divisor + m_step / 2) / m_step;
}

ResampledSource::Position ResampledSource::positionOf(std::uint64_t outputFrame) const noexcept {
    const std::uint64_t scaled = outputFrame * m_step;
    Position position{scaled / m_divisor, scaled % m_divisor};
    if (m_numRows != m_divisor) {  // too many positions for a table: the nearest row
        position.row = (position.row * m_numRows + m_divisor / 2) / m_divisor;
        if (position.row == m_numRows) {
            position.row = 0;
            ++position.frame;
        }
    }
    return position;
}

void ResampledSource::read(std::uint64_t first, std::span<float> out) {
    if (out.empty()) {
        return;
    }
    // m_block[0] is the input frame `start - kPointsBefore`: every output frame then has its points in the block.
    const std::uint64_t start = positionOf(first).frame;
    const std::uint64_t end = positionOf(first + out.size() - 1).frame;
    m_block.assign(static_cast<std::size_t>(end - start) + kNumPoints, 0.0f);

    const std::size_t missing = start < kPointsBefore ? kPointsBefore - static_cast<std::size_t>(start) : 0;
    const std::uint64_t readFirst = start + missing - kPointsBefore;
    if (readFirst < m_sound->numFrames()) {
        const std::size_t length = static_cast<std::size_t>(
            std::min<std::uint64_t>(m_block.size() - missing, m_sound->numFrames() - readFirst));
        m_sound->read(readFirst, std::span<float>(m_block).subspan(missing, length));
    }

    for (std::size_t n = 0; n < out.size(); ++n) {
        const Position position = positionOf(first + n);
        const float* input = m_block.data() + static_cast<std::size_t>(position.frame - start);
        const float* weights = m_table.data() + static_cast<std::size_t>(position.row) * kNumPoints;
        // Separate sums: without them compilers do not use vector instructions.
        std::array<float, kNumSums> sums{};
        for (std::size_t i = 0; i < kNumPoints; i += kNumSums) {
            for (std::size_t lane = 0; lane < kNumSums; ++lane) {
                sums[lane] += input[i + lane] * weights[i + lane];
            }
        }
        out[n] = std::accumulate(sums.begin(), sums.end(), 0.0f);
    }
}

}  // namespace muffledduck::mix
