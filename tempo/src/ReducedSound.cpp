#include "ReducedSound.hpp"

#include "PaddedSound.hpp"

#include <algorithm>
#include <cmath>
#include <numbers>

namespace muffledduck::tempo {
namespace {

constexpr std::uint32_t kReducedRate = 12000;
constexpr std::uint32_t kHalfTaps = 8;  ///< Of the low-pass, for each sample left out.
constexpr double kCutoff = 0.9;

[[nodiscard]] std::vector<float> makeLowPass(std::uint32_t decimation) {
    const int half = static_cast<int>(kHalfTaps * decimation);
    std::vector<float> taps(static_cast<std::size_t>(2 * half + 1));
    double sum = 0.0;
    for (int i = -half; i <= half; ++i) {
        const double x = std::numbers::pi * kCutoff * i / decimation;
        const double sinc = i == 0 ? 1.0 : std::sin(x) / x;
        const double value = sinc * (0.5 + 0.5 * std::cos(std::numbers::pi * i / (half + 1)));
        taps[static_cast<std::size_t>(i + half)] = static_cast<float>(value);
        sum += value;
    }
    for (float& tap : taps) {
        tap = static_cast<float>(tap / sum);
    }
    return taps;
}

}  // namespace

ReducedSound::ReducedSound(core::ISampleSource& sound, std::uint32_t sampleRate)
    : m_sound(sound), m_decimation(std::max(1u, sampleRate / kReducedRate)) {
    if (m_decimation > 1) {
        m_lowPass = makeLowPass(m_decimation);
    }
}

const float* ReducedSound::range(std::int64_t first, std::int64_t end) {
    const std::int64_t cachedEnd = m_first + static_cast<std::int64_t>(m_samples.size());
    // What is kept before `first`, so that a small step back does not read the sound again.
    const std::int64_t slack = 6000;
    if (first < m_first || first > cachedEnd) {
        m_more.clear();
        reduce(first, end, m_more);
        m_samples.swap(m_more);
        m_first = first;
    } else {
        if (end > cachedEnd) {
            m_more.clear();
            reduce(cachedEnd, end, m_more);
            m_samples.insert(m_samples.end(), m_more.begin(), m_more.end());
        }
        if (first - m_first > 2 * slack) {
            m_samples.erase(m_samples.begin(),
                            m_samples.begin() + static_cast<std::ptrdiff_t>(first - slack - m_first));
            m_first = first - slack;
        }
    }
    return m_samples.data() + (first - m_first);
}

void ReducedSound::reduce(std::int64_t first, std::int64_t end, std::vector<float>& out) {
    const std::int64_t decimation = m_decimation;
    const std::int64_t half = static_cast<std::int64_t>(m_lowPass.size() / 2);
    const std::int64_t blockFirst = first * decimation - half;
    const std::int64_t blockEnd = (end - 1) * decimation + half + 1;
    m_block.resize(static_cast<std::size_t>(blockEnd - blockFirst));
    readPadded(m_sound, blockFirst, m_block);
    if (m_decimation == 1) {
        out.insert(out.end(), m_block.begin(), m_block.end());
        return;
    }
    for (std::int64_t i = 0; i < end - first; ++i) {
        out.push_back(dotProduct(m_block.data() + i * decimation, m_lowPass.data(), m_lowPass.size()));
    }
}

}  // namespace muffledduck::tempo
