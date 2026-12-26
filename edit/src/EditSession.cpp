#include "muffledduck/edit/EditSession.hpp"

#include "CutLayer.hpp"
#include "FadeLayer.hpp"
#include "GainLayer.hpp"
#include "RepeatLayer.hpp"
#include "TrimLayer.hpp"

#include <cmath>
#include <stdexcept>
#include <utility>

namespace muffledduck::edit {
namespace {

constexpr double kMinSeconds = 0.05;
constexpr double kFadeSeconds = 0.005;
constexpr std::uint32_t kMaxCopies = 99;
constexpr double kGainRampSeconds = 0.01;
constexpr std::size_t kMaxGains = 8000;  // for one track, all its edits together
constexpr float kMinGainDb = -30.0f;
constexpr float kMaxGainDb = 18.0f;

[[nodiscard]] std::uint64_t framesOf(double seconds, double sampleRate) noexcept {
    return static_cast<std::uint64_t>(std::llround(seconds * sampleRate));
}

/// The gains of a Volume: at least one, in order inside the sound, none over another, and the edit's range is theirs.
[[nodiscard]] bool gainsFit(const Edit& edit, std::uint64_t length) noexcept {
    if (edit.gains.empty() || edit.gains.front().range.first != edit.range.first ||
        edit.gains.back().range.end != edit.range.end) {
        return false;
    }
    std::uint64_t after = 0;
    for (const Gain& gain : edit.gains) {
        const FrameRange range = gain.range;
        // Not `db < min || db > max`: that would let a NaN through.
        if (range.first < after || range.first >= range.end || range.end > length ||
            !(gain.db >= kMinGainDb && gain.db <= kMaxGainDb) || gain.db == 0.0f) {
            return false;
        }
        after = range.end;
    }
    return true;
}

}  // namespace

EditSession::EditSession(std::unique_ptr<core::ISampleSource> original, double sampleRate)
    : m_original(std::move(original)),
      m_minFrames(framesOf(kMinSeconds, sampleRate)),
      m_maxFrames(static_cast<std::uint64_t>(kMaxEditedSeconds * sampleRate)),  // down: never over the limit
      m_fadeFrames(framesOf(kFadeSeconds, sampleRate)),
      m_rampFrames(framesOf(kGainRampSeconds, sampleRate)) {}

bool EditSession::apply(EditKind kind, FrameRange range) { return apply(Edit{kind, range}); }

bool EditSession::apply(const Edit& edit) {
    const bool volume = edit.kind == EditKind::Volume;
    const std::size_t gains = volume ? edit.gains.size() : 0;
    const std::size_t before = m_gainsAfter.empty() ? 0 : m_gainsAfter.back();
    // A Volume has no shortest range: a gain may be shorter than any selection.
    if (volume ? !gainsFit(edit, sound().numFrames()) || gains > kMaxGains - before : !rangeFits(edit)) {
        return false;
    }
    m_gainsAfter.reserve(m_layers.size() + 1);  // So that nothing can throw between the two.
    m_layers.push_back(makeLayer(edit));
    m_gainsAfter.push_back(before + gains);
    return true;
}

bool EditSession::rangeFits(const Edit& edit) noexcept {
    const EditKind kind = edit.kind;
    const FrameRange range = edit.range;
    const std::uint64_t length = sound().numFrames();
    if (range.first > range.end || range.end > length || range.end - range.first < m_minFrames) {
        return false;
    }
    const std::uint64_t selected = range.end - range.first;
    if (kind == EditKind::Trim && selected == length) {
        return false;
    }
    if (kind == EditKind::Cut && length - selected < m_minFrames) {
        return false;
    }
    // Divided, not multiplied: `every` can be any number.
    return kind != EditKind::Repeat || (edit.copies >= 1 && edit.copies <= kMaxCopies && edit.every >= selected &&
                                        length <= m_maxFrames && edit.every <= (m_maxFrames - length) / edit.copies);
}

std::unique_ptr<core::ISampleSource> EditSession::makeLayer(const Edit& edit) {
    core::ISampleSource& below = sound();
    const FrameRange range = edit.range;
    switch (edit.kind) {
        case EditKind::Trim:
            return std::make_unique<TrimLayer>(below, range, m_fadeFrames);
        case EditKind::Cut:
            // A cut that touches an end has no joint: it keeps the rest, faded like a trim.
            if (range.first == 0) {
                return std::make_unique<TrimLayer>(below, FrameRange{range.end, below.numFrames()}, m_fadeFrames);
            }
            if (range.end == below.numFrames()) {
                return std::make_unique<TrimLayer>(below, FrameRange{0, range.first}, m_fadeFrames);
            }
            return std::make_unique<CutLayer>(below, range, m_fadeFrames);
        case EditKind::FadeIn:
            return std::make_unique<FadeLayer>(below, range, FadeLayer::Direction::In, m_fadeFrames);
        case EditKind::FadeOut:
            return std::make_unique<FadeLayer>(below, range, FadeLayer::Direction::Out, m_fadeFrames);
        case EditKind::Repeat:
            return std::make_unique<RepeatLayer>(below, range, edit.copies, edit.every, m_fadeFrames);
        case EditKind::Volume:
            return std::make_unique<GainLayer>(below, edit.gains, m_rampFrames);
    }
    throw std::invalid_argument("unknown edit");
}

bool EditSession::undo() noexcept {
    if (m_layers.empty()) {
        return false;
    }
    m_layers.pop_back();
    m_gainsAfter.pop_back();
    return true;
}

core::ISampleSource& EditSession::soundAfter(std::size_t edits) {
    if (edits > m_layers.size()) {
        throw std::out_of_range("fewer edits than asked for");
    }
    return edits == 0 ? *m_original : *m_layers[edits - 1];
}

core::ISampleSource& EditSession::sound() noexcept { return m_layers.empty() ? *m_original : *m_layers.back(); }

}  // namespace muffledduck::edit
