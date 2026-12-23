#include "muffledduck/edit/EditSession.hpp"

#include "CutLayer.hpp"
#include "FadeLayer.hpp"
#include "TrimLayer.hpp"

#include <cmath>
#include <stdexcept>
#include <utility>

namespace muffledduck::edit {
namespace {

constexpr double kMinSeconds = 0.05;
constexpr double kFadeSeconds = 0.005;

[[nodiscard]] std::uint64_t framesOf(double seconds, double sampleRate) noexcept {
    return static_cast<std::uint64_t>(std::llround(seconds * sampleRate));
}

}  // namespace

EditSession::EditSession(std::unique_ptr<core::ISampleSource> original, double sampleRate)
    : m_original(std::move(original)),
      m_minFrames(framesOf(kMinSeconds, sampleRate)),
      m_fadeFrames(framesOf(kFadeSeconds, sampleRate)) {}

bool EditSession::apply(EditKind kind, FrameRange range) {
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
    m_layers.push_back(makeLayer(kind, range));
    return true;
}

std::unique_ptr<core::ISampleSource> EditSession::makeLayer(EditKind kind, FrameRange range) {
    core::ISampleSource& below = sound();
    switch (kind) {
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
    }
    throw std::invalid_argument("unknown edit");
}

bool EditSession::undo() noexcept {
    if (m_layers.empty()) {
        return false;
    }
    m_layers.pop_back();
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
