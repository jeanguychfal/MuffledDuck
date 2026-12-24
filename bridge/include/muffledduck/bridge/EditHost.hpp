#pragma once

#include "muffledduck/edit/EditSession.hpp"

#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <vector>

namespace muffledduck::bridge {

/// One opened recording and its edits. The file stays open as long as this lives. Not real-time: it blocks on the disk
/// and allocates. One thread at a time (audio-control).
class EditHost {
public:
    static constexpr double kMaxSeconds = 1860.0;
    static constexpr std::uint32_t kMinSampleRate = 8000;
    static constexpr std::uint32_t kMaxSampleRate = 192000;
    static constexpr std::size_t kFramesPerPeak = 64;

    /// Throws: WavReader's errors, no sound, over 31 minutes, a rate outside 8000 to 192000 Hz.
    explicit EditHost(const std::filesystem::path& file);

    [[nodiscard]] std::uint32_t sampleRate() const noexcept { return m_sampleRate; }
    /// Of the edited sound.
    [[nodiscard]] std::uint64_t numFrames() const noexcept { return m_session.sound().numFrames(); }
    /// The shortest selection.
    [[nodiscard]] std::uint64_t minFrames() const noexcept { return m_session.minFrames(); }

    /// The largest |sample| of each group of kFramesPerPeak frames of the edited sound. Throws WavError.
    [[nodiscard]] std::vector<float> peaks();

    /// The new peaks. Empty: the edit is refused. If it throws, nothing has changed.
    [[nodiscard]] std::vector<float> apply(edit::EditKind kind, edit::FrameRange range);

    /// Takes back the last edit and gives the new peaks. Empty: there is none. If it throws, nothing has changed.
    [[nodiscard]] std::vector<float> undo();

    /// Writes a part of the edited sound as a 24-bit mono WAV, in blocks of 10 s. durable: synced at the end.
    /// Throws WavError; the caller deletes what was written.
    void write(edit::FrameRange range, const std::filesystem::path& file, bool durable);

private:
    std::uint32_t m_sampleRate = 0;       ///< Before m_session: set while it is made.
    mutable edit::EditSession m_session;  ///< Its sound() is not const, and numFrames() changes nothing.
};

}  // namespace muffledduck::bridge
