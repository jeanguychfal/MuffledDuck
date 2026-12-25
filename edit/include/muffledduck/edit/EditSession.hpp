#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/edit/Edit.hpp"

#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

namespace muffledduck::edit {

/// A sound and its edits, the last one on top. Each edit is a layer that reads the sound below it and changes what it
/// returns, so the original is never changed and nothing is held in memory. Not real-time. One thread at a time.
class EditSession {
public:
    /// Owns `original`, which must not be null.
    EditSession(std::unique_ptr<core::ISampleSource> original, double sampleRate);

    /// The shortest selection and the shortest result of a cut: 0.05 s, rounded to the nearest frame.
    [[nodiscard]] std::uint64_t minFrames() const noexcept { return m_minFrames; }

    /// Edits the frames of `edit.range` of the sound as it is now. False, and nothing changes: the range is outside
    /// the sound or shorter than minFrames(), a Trim of everything, a Cut that leaves less than minFrames(), or a
    /// Repeat with copies outside 1 to 99, `every` shorter than the range, or a result over kMaxEditedSeconds.
    bool apply(const Edit& edit);

    /// apply() of an edit that needs no more than its kind and range.
    bool apply(EditKind kind, FrameRange range);

    /// Takes back the last edit. False: there is nothing to undo.
    bool undo() noexcept;

    [[nodiscard]] std::size_t numEdits() const noexcept { return m_layers.size(); }

    /// The sound after the first `edits` edits. Valid until one of them is undone. Throws std::out_of_range.
    [[nodiscard]] core::ISampleSource& soundAfter(std::size_t edits);

    /// The sound after all the edits.
    [[nodiscard]] core::ISampleSource& sound() noexcept;

private:
    [[nodiscard]] std::unique_ptr<core::ISampleSource> makeLayer(const Edit& edit);

    std::unique_ptr<core::ISampleSource> m_original;
    std::vector<std::unique_ptr<core::ISampleSource>> m_layers;  ///< Each one reads the one before it.
    std::uint64_t m_minFrames = 0;
    std::uint64_t m_maxFrames = 0;   ///< kMaxEditedSeconds.
    std::uint64_t m_fadeFrames = 0;  ///< 5 ms: the blends and fades against clicks.
};

}  // namespace muffledduck::edit
