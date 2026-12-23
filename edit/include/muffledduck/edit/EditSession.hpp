#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

namespace muffledduck::edit {

/// Frames from `first` to `end`, without `end`.
struct FrameRange {
    std::uint64_t first = 0;
    std::uint64_t end = 0;
};

enum class EditKind { Trim, Cut, FadeIn, FadeOut };

/// A sound and its edits, the last one on top. Each edit is a layer that reads the sound below it and changes what it
/// returns, so the original is never changed and nothing is held in memory. Not real-time. One thread at a time.
class EditSession {
public:
    /// Owns `original`, which must not be null.
    EditSession(std::unique_ptr<core::ISampleSource> original, double sampleRate);

    /// The shortest selection and the shortest result of a cut: 0.05 s, rounded to the nearest frame.
    [[nodiscard]] std::uint64_t minFrames() const noexcept { return m_minFrames; }

    /// Edits the frames of `range` of the sound as it is now. False, and nothing changes: the range is outside the
    /// sound or shorter than minFrames(), a Trim of everything, or a Cut that leaves less than minFrames().
    bool apply(EditKind kind, FrameRange range);

    /// Takes back the last edit. False: there is nothing to undo.
    bool undo() noexcept;

    [[nodiscard]] std::size_t numEdits() const noexcept { return m_layers.size(); }

    /// The sound after the first `edits` edits. Valid until one of them is undone. Throws std::out_of_range.
    [[nodiscard]] core::ISampleSource& soundAfter(std::size_t edits);

    /// The sound after all the edits.
    [[nodiscard]] core::ISampleSource& sound() noexcept;

private:
    [[nodiscard]] std::unique_ptr<core::ISampleSource> makeLayer(EditKind kind, FrameRange range);

    std::unique_ptr<core::ISampleSource> m_original;
    std::vector<std::unique_ptr<core::ISampleSource>> m_layers;  ///< Each one reads the one before it.
    std::uint64_t m_minFrames = 0;
    std::uint64_t m_fadeFrames = 0;  ///< 5 ms: the blends and fades against clicks.
};

}  // namespace muffledduck::edit
