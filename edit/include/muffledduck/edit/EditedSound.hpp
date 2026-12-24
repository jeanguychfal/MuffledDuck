#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/edit/EditSession.hpp"

#include <memory>
#include <span>

namespace muffledduck::edit {

/// One edit of a track (ADR 0012).
struct Edit {
    EditKind kind = EditKind::Trim;
    FrameRange range;  ///< In frames of the sound that the edits before it leave.
};

/// `original` with `edits`, the first one first; without edits, `original` itself. Owns it, as the result does.
/// Throws std::invalid_argument: no original, or an edit is refused (as EditSession::apply).
[[nodiscard]] std::unique_ptr<core::ISampleSource> editedSound(std::unique_ptr<core::ISampleSource> original,
                                                               double sampleRate, std::span<const Edit> edits);

}  // namespace muffledduck::edit
