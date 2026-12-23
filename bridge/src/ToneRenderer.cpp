#include "muffledduck/bridge/ToneRenderer.hpp"

#include <algorithm>
#include <memory>

namespace muffledduck::bridge {
namespace {

constexpr std::size_t kChannels = 2;

}  // namespace

ToneRenderer::ToneRenderer() {
    m_tone = &m_chain.add(std::make_unique<core::SineGenerator>(440.0f, 0.0f));
    m_gain = &m_chain.add(std::make_unique<plugins::Gain>(-12.0f));
}

void ToneRenderer::prepare(double sampleRate, std::size_t maxFrames) {
    m_scratch.resize(kChannels, maxFrames);
    m_chain.prepare({sampleRate, maxFrames, kChannels});
}

void ToneRenderer::render(std::span<float> stereo) noexcept {
    float* out = stereo.data();
    std::size_t remaining = m_scratch.numFrames() == 0 ? 0 : stereo.size() / kChannels;
    if (remaining == 0) {
        std::fill(stereo.begin(), stereo.end(), 0.0f);
        return;
    }

    // A device may ask for more frames than our block size: process in chunks.
    while (remaining > 0) {
        const std::size_t frames = std::min(remaining, m_scratch.numFrames());
        core::AudioBufferView block = m_scratch.view(frames);
        m_chain.process(block);

        // The chain works on planar buffers; the output wants interleaved samples.
        for (std::size_t frame = 0; frame < frames; ++frame) {
            for (std::size_t ch = 0; ch < kChannels; ++ch) {
                *out++ = block.channel(ch)[frame];
            }
        }
        remaining -= frames;
    }
}

}  // namespace muffledduck::bridge
