#include "PitchPath.hpp"

#include <algorithm>
#include <cmath>
#include <numbers>

namespace muffledduck::tune {
namespace {

constexpr double kFramesPerSecond = 100.0;
constexpr std::size_t kFramesPerStep = 100;
constexpr std::uint32_t kReducedRate = 16000;
constexpr std::uint32_t kHalfTaps = 8;  ///< Of the low-pass, for each sample left out.
constexpr double kCutoff = 0.9;
constexpr double kMinHz = 69.0;
constexpr double kMaxHz = 1400.0;
constexpr float kSilenceRms = 0.0005f;
constexpr float kCandidateMax = 0.45f;
constexpr double kDifferenceCost = 2.0 / 3.0;  ///< Of the square root of the difference: it sees ratios.
constexpr double kOctaveCost = 0.04;
constexpr double kNoNoteCost = 0.45;
constexpr double kVoicingCost = 0.15;
constexpr std::size_t kMaxGapFrames = 6;
constexpr float kGapMax = 0.7f;
constexpr float kGapMaxRatio = 2.5f;  ///< Between the periods on both sides of a gap.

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

float dotProduct(const float* a, const float* b, std::size_t size) noexcept {
    std::array<float, 8> sums{};
    std::size_t i = 0;
    for (; i + sums.size() <= size; i += sums.size()) {
        for (std::size_t k = 0; k < sums.size(); ++k) {
            sums[k] += a[i + k] * b[i + k];
        }
    }
    float total = 0.0f;
    for (const float sum : sums) {
        total += sum;
    }
    for (; i < size; ++i) {
        total += a[i] * b[i];
    }
    return total;
}

PitchPath::PitchPath(core::ISampleSource& sound, std::uint32_t sampleRate)
    : m_sound(sound), m_sampleRate(sampleRate), m_decimation(std::max(1u, sampleRate / kReducedRate)) {
    const double reducedRate = static_cast<double>(sampleRate) / m_decimation;
    m_hop = static_cast<std::uint32_t>(std::llround(reducedRate / kFramesPerSecond));

    dsp::YinSettings settings;
    settings.sampleRate = reducedRate;
    settings.windowSize = 64;
    while (settings.windowSize / 2 <= static_cast<std::size_t>(std::ceil(reducedRate / kMinHz)) + 2) {
        settings.windowSize *= 2;
    }
    settings.minFrequencyHz = kMinHz;
    settings.maxFrequencyHz = std::min(kMaxHz, reducedRate / 3.0);
    settings.silenceRms = kSilenceRms;
    m_yin.prepare(settings);

    if (m_decimation > 1) {
        m_lowPass = makeLowPass(m_decimation);
    }
    m_frames.resize(static_cast<std::size_t>(sound.numFrames() / hop()) + 1);
}

bool PitchPath::readFrames() {
    if (m_framesDone == m_frames.size()) {
        return true;
    }
    const std::size_t end = std::min(m_frames.size(), m_framesDone + kFramesPerStep);
    const std::int64_t half = static_cast<std::int64_t>(m_yin.windowSize() / 2);
    const std::int64_t first = static_cast<std::int64_t>(m_framesDone * m_hop) - half;
    readReduced(first, static_cast<std::int64_t>((end - 1) * m_hop) + half);
    for (std::size_t k = m_framesDone; k < end; ++k) {
        const std::span<const float> window =
            std::span<const float>(m_reduced).subspan((k - m_framesDone) * m_hop, m_yin.windowSize());
        findCandidates(window, m_frames[k]);
    }
    m_framesDone = end;
    return m_framesDone == m_frames.size();
}

/// Fills m_reduced with the reduced samples [first, end). Outside the sound there is silence.
void PitchPath::readReduced(std::int64_t first, std::int64_t end) {
    const std::int64_t decimation = m_decimation;
    const std::int64_t half = static_cast<std::int64_t>(m_lowPass.size() / 2);
    const std::int64_t blockFirst = first * decimation - half;
    const std::int64_t blockEnd = (end - 1) * decimation + half + 1;
    m_block.assign(static_cast<std::size_t>(blockEnd - blockFirst), 0.0f);

    const std::int64_t from = std::max<std::int64_t>(0, blockFirst);
    const std::int64_t to = std::min(blockEnd, static_cast<std::int64_t>(m_sound.numFrames()));
    if (to > from) {
        m_sound.read(static_cast<std::uint64_t>(from),
                     std::span<float>(m_block).subspan(static_cast<std::size_t>(from - blockFirst),
                                                       static_cast<std::size_t>(to - from)));
    }

    if (m_decimation == 1) {
        m_reduced = m_block;
        return;
    }
    m_reduced.resize(static_cast<std::size_t>(end - first));
    for (std::size_t i = 0; i < m_reduced.size(); ++i) {
        m_reduced[i] = dotProduct(m_block.data() + i * m_decimation, m_lowPass.data(), m_lowPass.size());
    }
}

void PitchPath::findCandidates(std::span<const float> window, PathFrame& frame) noexcept {
    frame.rms = m_yin.detect(window).rms;
    frame.numCandidates = 0;
    frame.lowest = std::numeric_limits<float>::infinity();
    if (frame.rms < kSilenceRms) {
        return;  // detect() left the difference of an earlier window
    }
    const std::span<const float> difference = m_yin.normalizedDifference();
    for (std::size_t tau = m_yin.minLag(); tau <= m_yin.maxLag(); ++tau) {
        const float centre = difference[tau];
        const float left = difference[tau - 1];
        const float right = difference[tau + 1];
        frame.lowest = std::min(frame.lowest, centre);
        if (!(centre < kCandidateMax && centre <= left && centre < right)) {
            continue;
        }
        const double denominator = static_cast<double>(left) - 2.0 * centre + right;
        const double offset = denominator > 0.0 ? 0.5 * (left - right) / denominator : 0.0;
        const double value = centre - 0.25 * (left - right) * offset;
        const double lag = (static_cast<double>(tau) + offset) * m_decimation;
        const float cost =
            static_cast<float>(kDifferenceCost * std::sqrt(std::max(0.0, value)) +
                                              kOctaveCost * std::log2(kMaxHz * lag / m_sampleRate));

        // Keep the lowest costs.
        std::size_t slot = frame.numCandidates;
        if (slot == kMaxCandidates) {
            slot =
                static_cast<std::size_t>(std::max_element(frame.cost.begin(), frame.cost.end()) - frame.cost.begin());
            if (frame.cost[slot] <= cost) {
                continue;
            }
        } else {
            ++frame.numCandidates;
        }
        frame.lag[slot] = static_cast<float>(lag);
        frame.cost[slot] = cost;
    }
}

void PitchPath::findPath() {
    choosePath(m_frames);
    fillShortGaps(m_frames);
}

void choosePath(std::span<PathFrame> frames) {
    if (frames.empty()) {
        return;
    }
    // Viterbi. The states of a frame: its candidates, then "no note".
    constexpr std::size_t kStates = kMaxCandidates + 1;
    std::vector<std::array<std::uint8_t, kStates>> back(frames.size());
    std::array<double, kStates> total{};
    std::size_t previous = 0;  // candidates of the frame before; before the first one there is "no note" alone

    for (std::size_t k = 0; k < frames.size(); ++k) {
        const PathFrame& frame = frames[k];
        std::array<double, kStates> next{};
        for (std::size_t state = 0; state <= frame.numCandidates; ++state) {
            const bool noNote = state == frame.numCandidates;
            double best = 0.0;
            for (std::size_t from = 0; from <= previous; ++from) {
                const bool fromNoNote = from == previous;
                double step = 0.0;
                if (noNote != fromNoNote) {
                    step = kVoicingCost;
                } else if (!noNote) {
                    step = std::fabs(std::log2(static_cast<double>(frame.lag[state]) / frames[k - 1].lag[from]));
                }
                const double cost = total[from] + step;
                if (from == 0 || cost < best) {
                    best = cost;
                    back[k][state] = static_cast<std::uint8_t>(from);
                }
            }
            next[state] = best + (noNote ? kNoNoteCost : static_cast<double>(frame.cost[state]));
        }
        total = next;
        previous = frame.numCandidates;
    }

    std::size_t state = static_cast<std::size_t>(
        std::min_element(total.begin(), total.begin() + static_cast<std::ptrdiff_t>(previous) + 1) - total.begin());
    for (std::size_t k = frames.size(); k-- > 0;) {
        PathFrame& frame = frames[k];
        frame.period = state < frame.numCandidates ? frame.lag[state] : 0.0f;
        state = back[k][state];
    }
}

void fillShortGaps(std::span<PathFrame> frames) noexcept {
    std::size_t first = 1;  // a gap has a note before it
    while (first < frames.size()) {
        if (frames[first].period > 0.0f || frames[first - 1].period <= 0.0f) {
            ++first;
            continue;
        }
        std::size_t end = first;
        bool close = true;
        while (end < frames.size() && frames[end].period <= 0.0f) {
            close = close && frames[end].lowest < kGapMax;
            ++end;
        }
        const std::size_t count = end - first;
        if (close && end < frames.size() && count <= kMaxGapFrames &&
            std::max(frames[first - 1].period, frames[end].period) <=
                kGapMaxRatio * std::min(frames[first - 1].period, frames[end].period)) {
            const double before = frames[first - 1].period;
            const double ratio = frames[end].period / before;
            for (std::size_t i = 1; i <= count; ++i) {
                const double place = static_cast<double>(i) / static_cast<double>(count + 1);
                frames[first + i - 1].period = static_cast<float>(before * std::pow(ratio, place));
            }
        }
        first = end + 1;
    }
}

}  // namespace muffledduck::tune
