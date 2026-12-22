#pragma once

#include "muffledduck/core/AudioBuffer.hpp"

#include <filesystem>
#include <stdexcept>

namespace muffledduck::io {

class WavError : public std::runtime_error {
public:
    using std::runtime_error::runtime_error;
};

struct WavData {
    core::AudioBuffer buffer;
    double sampleRate = 0.0;
};

/// Reads 16-bit PCM, 24-bit PCM or 32-bit float WAV files. Throws WavError.
[[nodiscard]] WavData readWav(const std::filesystem::path& path);

/// Length in seconds, from the chunk headers only. Throws WavError if it is not a WAV file that readWav() can read.
[[nodiscard]] double readWavDuration(const std::filesystem::path& path);

/// Writes a 32-bit float WAV file. Throws WavError.
void writeWav(const std::filesystem::path& path, core::AudioBuffer& buffer, double sampleRate);

}  // namespace muffledduck::io
