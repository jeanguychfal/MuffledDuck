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

void check(const SplicePlan& plan, std::uint32_t sampleRate, const Warp& warp, std::uint64_t numFrames) {
    const double farthest = kFarthestSeconds * sampleRate;
    std::int64_t shift = 0;
    const auto within = [&warp, &shift, farthest](std::uint64_t frame) {
        if (std::fabs(warp.offset(shift, static_cast<std::int64_t>(frame))) > farthest) {
            throw std::invalid_argument("the plan leads too far from the ideal place");
        }
    };
    // The error changes evenly between two splices or nodes: it is bounded by what it is at them.
    std::size_t node = 0;
    const auto withinAtNodes = [&warp, &node, &within](std::uint64_t end) {
        for (; node < warp.pieces().size() && static_cast<std::uint64_t>(warp.pieces()[node].heard) <= end; ++node) {
            within(static_cast<std::uint64_t>(warp.pieces()[node].heard));
        }
    };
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
        withinAtNodes(splice.at);
        within(splice.at);
        previous = splice.at;
        shift = splice.shift;
        within(splice.at);
    }
    if (plan.until > numFrames) {
        throw std::invalid_argument("the plan goes beyond the result");
    }
    if (plan.until > 0) {
        withinAtNodes(plan.until - 1);
        within(plan.until - 1);
    }
}

void checkSound(const core::ISampleSource* sound, std::uint32_t sampleRate) {
    if (sound == nullptr) {
        throw std::invalid_argument("no sound");
    }
    if (sampleRate < kLowestRate || sampleRate > kHighestRate) {
        throw std::invalid_argument("the sample rate must be 8000 to 192000");
    }
}

[[nodiscard]] std::uint64_t lengthAt(std::uint64_t frames, std::uint64_t tempo) noexcept {
    return (frames * kSameTempo + tempo / 2) / tempo;
}

/// The line of one tempo: its speed is the tempo itself, not that of the two ends.
[[nodiscard]] Warp steady(std::uint32_t tempo) { return Warp({{0, 0, tempo, kSameTempo}}); }

/// The tempo of the two nodes {0, 0} and {frames, length}: the nearest one that gives this length, if any does.
[[nodiscard]] std::optional<std::uint32_t> tempoOf(std::uint64_t frames, std::uint64_t length) noexcept {
    if (length == 0 || length > 2 * frames) {
        return std::nullopt;
    }
    const std::uint64_t tempo = (frames * kSameTempo + length / 2) / length;
    if (tempo < kSlowest || tempo > kFastest || lengthAt(frames, tempo) != length) {
        return std::nullopt;
    }
    return static_cast<std::uint32_t>(tempo);
}

/// Throws std::invalid_argument: nodes that do not fit a sound of `frames`, or a speed outside the limits.
[[nodiscard]] Warp varying(const std::vector<Node>& nodes, std::uint64_t frames) {
    if (nodes.size() < 2 || nodes.front().sound != 0 || nodes.front().heard != 0 || nodes.back().sound != frames) {
        throw std::invalid_argument("the nodes do not fit the sound");
    }
    if (nodes.size() == 2) {
        if (const std::optional<std::uint32_t> tempo = tempoOf(frames, nodes.back().heard)) {
            return steady(*tempo);
        }
    }
    std::vector<Warp::Piece> pieces;
    pieces.reserve(nodes.size() - 1);
    for (std::size_t i = 1; i < nodes.size(); ++i) {
        const Node& from = nodes[i - 1];
        const Node& to = nodes[i];
        if (to.sound <= from.sound || to.sound > frames || to.heard <= from.heard) {
            throw std::invalid_argument("the nodes do not increase");
        }
        const std::uint64_t sound = to.sound - from.sound;
        const std::uint64_t heard = to.heard - from.heard;
        // One frame of the result either way: a node is a whole frame. The first test also bounds `heard`.
        if (heard - 1 > sound * kSameTempo / kSlowest || (heard + 1) * kFastest < sound * kSameTempo) {
            throw std::invalid_argument("the tempo must be 70 to 150%");
        }
        pieces.push_back({static_cast<std::int64_t>(from.heard), static_cast<std::int64_t>(from.sound),
                          static_cast<std::int64_t>(sound), static_cast<std::int64_t>(heard)});
    }
    return Warp(std::move(pieces));
}

}  // namespace

TempoSource::TempoSource(std::unique_ptr<core::ISampleSource> sound, std::uint32_t sampleRate, std::uint32_t tempo,
                         SplicePlan known)
    : m_sound(std::move(sound)), m_sampleRate(sampleRate), m_plan(std::move(known)) {
    checkSound(m_sound.get(), sampleRate);
    if (tempo < kSlowest || tempo > kFastest) {
        throw std::invalid_argument("the tempo must be 70 to 150%");
    }
    m_numFrames = lengthAt(m_sound->numFrames(), tempo);
    m_pieceFrames = static_cast<std::uint64_t>(roundToFrames(kPieceSeconds * sampleRate * kSameTempo / tempo));
    start(steady(tempo));
}

TempoSource::TempoSource(std::unique_ptr<core::ISampleSource> sound, std::uint32_t sampleRate, std::vector<Node> nodes,
                         SplicePlan known)
    : m_sound(std::move(sound)), m_sampleRate(sampleRate), m_plan(std::move(known)) {
    checkSound(m_sound.get(), sampleRate);
    Warp warp = varying(nodes, m_sound->numFrames());
    m_numFrames = nodes.back().heard;
    // As at its tempo where there is one: pieces of 5 s of sound.
    const Warp::Piece& first = warp.pieces().front();
    const double piece = kPieceSeconds * sampleRate;
    m_pieceFrames = static_cast<std::uint64_t>(roundToFrames(
        warp.pieces().size() == 1 ? piece * static_cast<double>(first.den) / static_cast<double>(first.num) : piece));
    start(std::move(warp));
}

void TempoSource::start(Warp warp) {
    check(m_plan, m_sampleRate, warp, m_numFrames);
    m_finder = std::make_unique<SpliceFinder>(*m_sound, m_sampleRate, std::move(warp), m_numFrames);
}

TempoSource::~TempoSource() = default;

std::uint64_t TempoSource::numFrames() const noexcept { return m_numFrames; }

bool TempoSource::plan(std::uint64_t end) {
    end = std::min(end, m_numFrames);
    const std::uint64_t target = std::min(end, m_plan.until + m_pieceFrames);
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

    if (m_finder->warp().isAsRecorded()) {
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
