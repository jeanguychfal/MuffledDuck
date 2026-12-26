#pragma once

#include <cstdint>
#include <vector>

namespace muffledduck::edit {

/// Frames from `first` to `end`, without `end`.
struct FrameRange {
    std::uint64_t first = 0;
    std::uint64_t end = 0;
};

enum class EditKind { Trim, Cut, FadeIn, FadeOut, Repeat, Volume };

/// A change of volume of a part of the sound (ADR 0017).
struct Gain {
    FrameRange range;
    float db = 0.0f;
};

/// One edit of a track (ADR 0012, 0016 and 0017).
struct Edit {
    EditKind kind = EditKind::Trim;
    /// In frames of the sound that the edits before it leave. Volume: from its first gain to the end of its last.
    FrameRange range;
    std::uint32_t copies = 0;   ///< Repeat only.
    std::uint64_t every = 0;    ///< Repeat only: from the start of one copy to that of the next.
    std::vector<Gain> gains{};  ///< Volume only: in order, and none over another.
};

/// The longest sound that edits may make: 31 minutes.
inline constexpr double kMaxEditedSeconds = 1860.0;

}  // namespace muffledduck::edit
