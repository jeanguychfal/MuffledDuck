#pragma once

#include "muffledduck/io/WavFile.hpp"

#include <cstdint>
#include <cstdio>
#include <filesystem>
#include <memory>
#include <span>
#include <vector>

namespace muffledduck::io {

/// A mono 24-bit PCM WAV file that grows, and is complete and readable after every append().
/// Not real-time: it blocks on the disk. One thread at a time.
class WavAppender {
public:
    /// Creates or replaces the file, with no sound in it. Throws WavError.
    WavAppender(const std::filesystem::path& path, std::uint32_t sampleRate);

    /// Writes the samples, then the header, then syncs, so that they also survive a power loss.
    /// Throws WavError, also above 2 GB; the file then still holds the previous appends.
    void append(std::span<const float> mono);

    /// Frames of the appends that succeeded.
    [[nodiscard]] std::uint64_t numFrames() const noexcept { return m_numFrames; }

private:
    struct FileCloser {
        void operator()(std::FILE* file) const noexcept;
    };

    void writeAt(std::uint64_t offset, std::span<const std::uint8_t> bytes);
    void writeHeader(std::uint64_t numFrames);
    void sync();

    std::unique_ptr<std::FILE, FileCloser> m_file;
    std::uint32_t m_sampleRate = 0;
    std::uint64_t m_numFrames = 0;
    std::vector<std::uint8_t> m_bytes;  ///< The samples of one append, as they go to the file.
};

}  // namespace muffledduck::io
