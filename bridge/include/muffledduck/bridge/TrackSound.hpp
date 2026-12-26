#pragma once

#include "muffledduck/edit/EditedSound.hpp"

#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <span>
#include <vector>

namespace muffledduck::bridge {

inline constexpr double kMaxSoundSeconds = edit::kMaxEditedSeconds;
inline constexpr std::uint32_t kMinSampleRate = 8000;
inline constexpr std::uint32_t kMaxSampleRate = 192000;
inline constexpr std::size_t kFramesPerPeak = 64;

/// What is drawn of a track, and what its edits are checked against.
struct TrackShape {
    std::uint32_t sampleRate = 0;
    std::uint64_t recordedFrames = 0;  ///< Of the file.
    std::uint64_t numFrames = 0;       ///< Of the edited sound.
    std::uint64_t minFrames = 0;       ///< The shortest selection.
    std::vector<float> peaks;          ///< The loudest of every kFramesPerPeak frames of the edited sound.
};

/// How loud a track is, for the sounds of the Volume tool (ADR 0017).
struct TrackLoudness {
    std::uint32_t sampleRate = 0;
    std::vector<float> powers;  ///< edit::loudnessOf the edited sound: one for each 10 ms.
};

/// Opens, reads, closes. Not real-time: it blocks on the disk and allocates. One job, no state (audio-control).
/// Throws: WavReader's errors, no sound, over 31 minutes, a rate outside 8000 to 192000 Hz, an edit refused. No path in
/// the messages of its own.
[[nodiscard]] TrackShape readTrack(const std::filesystem::path& file, std::span<const edit::Edit> edits);

/// The loudness of the edited sound, without its autotune. As readTrack in everything else.
[[nodiscard]] TrackLoudness readLoudness(const std::filesystem::path& file, std::span<const edit::Edit> edits);

}  // namespace muffledduck::bridge
