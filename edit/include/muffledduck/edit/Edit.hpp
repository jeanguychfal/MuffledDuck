#pragma once

#include <cstdint>

namespace muffledduck::edit {

/// Frames from `first` to `end`, without `end`.
struct FrameRange {
    std::uint64_t first = 0;
    std::uint64_t end = 0;
};

enum class EditKind { Trim, Cut, FadeIn, FadeOut, Repeat };

/// One edit of a track (ADR 0012 and 0016).
struct Edit {
    EditKind kind = EditKind::Trim;
    FrameRange range;          ///< In frames of the sound that the edits before it leave.
    std::uint32_t copies = 0;  ///< Repeat only.
    std::uint64_t every = 0;   ///< Repeat only: from the start of one copy to that of the next.
};

/// The longest sound that edits may make: 31 minutes.
inline constexpr double kMaxEditedSeconds = 1860.0;

}  // namespace muffledduck::edit
