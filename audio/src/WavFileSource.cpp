#include "muffledduck/audio/WavFileSource.hpp"

#include "muffledduck/io/WavFile.hpp"

#include <algorithm>

namespace muffledduck::audio {

std::vector<float> WavFileSource::readMono(const std::filesystem::path& path, double& sampleRate) {
    io::WavData data = io::readWav(path);
    sampleRate = data.sampleRate;
    const core::AudioBufferView view = data.buffer.view();
    std::vector<float> mono(view.numFrames(), 0.0f);
    const float scale = view.numChannels() > 0 ? 1.0f / static_cast<float>(view.numChannels()) : 0.0f;
    for (std::size_t ch = 0; ch < view.numChannels(); ++ch) {
        const std::span<const float> channel = view.channel(ch);
        for (std::size_t i = 0; i < mono.size(); ++i) {
            mono[i] += channel[i] * scale;
        }
    }
    return mono;
}

WavFileSource::WavFileSource(const std::filesystem::path& path, bool loop) : ThreadedSource(48000.0), m_loop(loop) {
    double rate = 0.0;
    m_samples = readMono(path, rate);
    setSampleRate(rate);
}

bool WavFileSource::renderBlock(std::span<float> block) noexcept {
    if (m_samples.empty()) {
        return false;
    }
    std::size_t written = 0;
    while (written < block.size()) {
        if (m_position >= m_samples.size()) {
            if (!m_loop) {
                std::fill(block.begin() + static_cast<std::ptrdiff_t>(written), block.end(), 0.0f);
                return written > 0;
            }
            m_position = 0;
        }
        const std::size_t count = std::min(block.size() - written, m_samples.size() - m_position);
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(m_position), count,
                    block.begin() + static_cast<std::ptrdiff_t>(written));
        written += count;
        m_position += count;
    }
    return true;
}

}  // namespace muffledduck::audio
