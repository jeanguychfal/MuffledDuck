#include "muffledduck/tempo/TempoSource.hpp"

#include "PaddedSound.hpp"
#include "SpliceFinder.hpp"

#include <algorithm>
#include <cmath>
#include <numbers>
#include <optional>
#include <stdexcept>
#include <utility>

namespace muffledduck::tempo {
namespace {

constexpr std::uint32_t kLowestRate = 8000;
constexpr std::uint32_t kHighestRate = 192000;
constexpr double kFarthestSeconds = 0.014;
constexpr double kPieceSeconds = 5.0;
constexpr double kEndFadeSeconds = 0.005;

/// How far, in frames of the sound, the frame `at` of the result with `shift` is from the ideal place.
[[nodiscard]] double distance(std::uint64_t at, std::int64_t shift, std::uint32_t tempo) noexcept {
    const double frame = static_cast<double>(at);
    return std::fabs(frame + static_cast<double>(shift) - frame * tempo / kSameTempo);
}

void check(const SplicePlan& plan, std::uint32_t sampleRate, std::uint32_t tempo, std::uint64_t numFrames) {
    const double farthest = kFarthestSeconds * sampleRate;
    std::int64_t shift = 0;
    std::optional<std::uint64_t> previous;
    for (const Splice& splice : plan.splices) {
        if (previous && splice.at <= *previous) {
            throw std::invalid_argument("the splices of the plan do not increase");
        }
        if (splice.at >= numFrames) {
            throw std::invalid_argument("the plan goes beyond the result");
        }
        if (!(splice.match >= 0.0f && splice.match <= 1.0f)) {  // false for NaN too
            throw std::invalid_argument("the match of a splice is not 0 to 1");
        }
        // The error changes evenly between two splices: its two ends bound it.
        if (distance(splice.at, shift, tempo) > farthest || distance(splice.at, splice.shift, tempo) > farthest) {
            throw std::invalid_argument("the plan leads too far from the ideal place");
        }
        previous = splice.at;
        shift = splice.shift;
    }
    if (plan.until > numFrames) {
        throw std::invalid_argument("the plan goes beyond the result");
    }
    if (plan.until > 0 && distance(plan.until - 1, shift, tempo) > farthest) {
        throw std::invalid_argument("the plan leads too far from the ideal place");
    }
}

}  // namespace

TempoSource::TempoSource(std::unique_ptr<core::ISampleSource> sound, std::uint32_t sampleRate, std::uint32_t tempo,
                         SplicePlan known)
    : m_sound(std::move(sound)), m_sampleRate(sampleRate), m_tempo(tempo), m_plan(std::move(known)) {
    if (!m_sound) {
        throw std::invalid_argument("no sound");
    }
    if (sampleRate < kLowestRate || sampleRate > kHighestRate) {
        throw std::invalid_argument("the sample rate must be 8000 to 192000");
    }
    if (tempo < kSlowest || tempo > kFastest) {
        throw std::invalid_argument("the tempo must be 70 to 150%");
    }
    m_numFrames = (m_sound->numFrames() * kSameTempo + tempo / 2) / tempo;
    check(m_plan, sampleRate, tempo, m_numFrames);
    m_finder = std::make_unique<SpliceFinder>(*m_sound, sampleRate, tempo, m_numFrames);
}

TempoSource::~TempoSource() = default;

std::uint64_t TempoSource::numFrames() const noexcept { return m_numFrames; }

bool TempoSource::plan(std::uint64_t end) {
    end = std::min(end, m_numFrames);
    const std::uint64_t piece =
        static_cast<std::uint64_t>(roundToFrames(kPieceSeconds * m_sampleRate * kSameTempo / m_tempo));
    const std::uint64_t target = std::min(end, m_plan.until + piece);
    while (m_plan.until < target) {
        planNextSplice();
    }
    return m_plan.until >= end;
}

void TempoSource::planNextSplice() {
    const std::optional<Splice> previous =
        m_plan.splices.empty() ? std::nullopt : std::optional<Splice>(m_plan.splices.back());
    const std::optional<Splice> splice = m_finder->next(previous);
    if (!splice) {
        m_plan.until = m_numFrames;
        return;
    }
    m_plan.splices.push_back(*splice);
    m_plan.until = std::min(m_numFrames, splice->at + m_finder->gapFrames());
}

void TempoSource::read(std::uint64_t first, std::span<float> out) {
    if (out.empty()) {
        return;
    }
    const std::uint64_t end = first + out.size();
    while (!plan(end)) {
    }

    const std::int64_t fade = static_cast<std::int64_t>(m_finder->fadeFrames());
    const std::vector<Splice>& splices = m_plan.splices;
    const std::int64_t last = static_cast<std::int64_t>(end);
    std::int64_t n = static_cast<std::int64_t>(first);
    while (n < last) {
        // The splices whose fade has begun at n.
        const std::size_t begun = static_cast<std::size_t>(
            std::upper_bound(splices.begin(), splices.end(), n,
                             [fade](std::int64_t frame, const Splice& splice) {
                                 return frame < static_cast<std::int64_t>(splice.at) - fade / 2;
                             }) -
            splices.begin());
        std::int64_t stop = last;
        if (begun < splices.size()) {
            stop = std::min(stop, static_cast<std::int64_t>(splices[begun].at) - fade / 2);
        }
        const std::int64_t shift = begun > 0 ? splices[begun - 1].shift : 0;
        const std::int64_t fadeFirst = begun > 0 ? static_cast<std::int64_t>(splices[begun - 1].at) - fade / 2 : 0;
        const bool fading = begun > 0 && n < fadeFirst + fade;
        if (fading) {
            stop = std::min(stop, fadeFirst + fade);
        }
        const std::span<float> part = out.subspan(static_cast<std::size_t>(n - static_cast<std::int64_t>(first)),
                                                  static_cast<std::size_t>(stop - n));
        if (!fading) {
            readPadded(*m_sound, n + shift, part);
        } else {
            const std::int64_t oldShift = begun > 1 ? splices[begun - 2].shift : 0;
            m_old.resize(part.size());
            m_new.resize(part.size());
            readPadded(*m_sound, n + oldShift, m_old);
            readPadded(*m_sound, n + shift, m_new);
            const double match = splices[begun - 1].match;
            for (std::size_t i = 0; i < part.size(); ++i) {
                const double v =
                    (static_cast<double>(n - fadeFirst) + static_cast<double>(i) + 0.5) / static_cast<double>(fade);
                const double g = 0.5 - 0.5 * std::cos(std::numbers::pi * v);
                const double h = 1.0 - g;
                // Divided so that two sides alike by `match` keep their loudness.
                const double loudness = std::sqrt(g * g + h * h + 2.0 * g * h * match);
                part[i] = static_cast<float>((h * m_old[i] + g * m_new[i]) / loudness);
            }
        }
        n = stop;
    }

    if (m_tempo == kSameTempo) {
        return;
    }
    // The end of the result can be E away from the end of the sound: it fades out.
    const std::uint64_t ramp = static_cast<std::uint64_t>(roundToFrames(kEndFadeSeconds * m_sampleRate));
    for (std::uint64_t frame = std::max(first, m_numFrames - std::min(ramp, m_numFrames)); frame < end; ++frame) {
        out[static_cast<std::size_t>(frame - first)] *=
            static_cast<float>(static_cast<double>(m_numFrames - 1 - frame) / static_cast<double>(ramp));
    }
}

}  // namespace muffledduck::tempo
