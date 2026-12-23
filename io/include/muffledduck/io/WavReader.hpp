#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <cstdint>
#include <filesystem>
#include <fstream>
#include <span>
#include <vector>

namespace muffledduck::io {

/// A mono WAV file of any format of readWav(), read in blocks. Keeps the file open.
/// Not real-time: it blocks on the disk. One thread at a time.
class WavReader final : public core::ISampleSource {
public:
    /// Throws WavError: not such a file, or not mono.
    explicit WavReader(const std::filesystem::path& path);

    [[nodiscard]] std::uint32_t sampleRate() const noexcept { return m_sampleRate; }
    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_numFrames; }

    /// Throws WavError: the frames are not all in the sound, or the file cannot be read.
    void read(std::uint64_t first, std::span<float> out) override;

private:
    std::ifstream m_file;
    std::uint64_t m_dataOffset = 0;  ///< Of the first sample, in bytes from the start of the file.
    std::uint64_t m_numFrames = 0;
    std::uint32_t m_sampleRate = 0;
    std::uint16_t m_format = 0;
    std::uint16_t m_bits = 0;
    std::vector<std::uint8_t> m_bytes;  ///< The samples of one read, as they are in the file.
};

}  // namespace muffledduck::io
