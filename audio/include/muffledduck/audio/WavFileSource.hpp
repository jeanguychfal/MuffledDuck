#pragma once

#include "muffledduck/audio/ThreadedSource.hpp"

#include <filesystem>
#include <vector>

namespace muffledduck::audio {

/// Plays a WAV file (mixed down to mono) at real-time speed, as if it came from a microphone.
class WavFileSource final : public ThreadedSource {
public:
    /// Throws io::WavError if the file cannot be read.
    explicit WavFileSource(const std::filesystem::path& path, bool loop = true);
    ~WavFileSource() override { stop(); }

    [[nodiscard]] std::string_view name() const noexcept override { return "WAV file"; }
    [[nodiscard]] std::size_t numFrames() const noexcept { return m_samples.size(); }

    /// Mono mix of a WAV file and its sample rate. Throws io::WavError.
    static std::vector<float> readMono(const std::filesystem::path& path, double& sampleRate);

private:
    bool renderBlock(std::span<float> block) noexcept override;
    void rewind() noexcept override { m_position = 0; }

    std::vector<float> m_samples;
    bool m_loop;
    std::size_t m_position = 0;
};

}  // namespace muffledduck::audio
