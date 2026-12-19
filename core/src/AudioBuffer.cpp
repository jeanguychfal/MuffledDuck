#include "muffledduck/core/AudioBuffer.hpp"

#include <algorithm>
#include <cassert>

namespace muffledduck::core {

AudioBuffer::AudioBuffer(std::size_t numChannels, std::size_t numFrames) {
    resize(numChannels, numFrames);
}

void AudioBuffer::resize(std::size_t numChannels, std::size_t numFrames) {
    m_data.assign(numChannels, std::vector<float>(numFrames, 0.0f));
    m_pointers.resize(numChannels);
    for (std::size_t ch = 0; ch < numChannels; ++ch) {
        m_pointers[ch] = m_data[ch].data();
    }
    m_numFrames = numFrames;
}

void AudioBuffer::clear() noexcept {
    for (std::vector<float>& channel : m_data) {
        std::fill(channel.begin(), channel.end(), 0.0f);
    }
}

AudioBufferView AudioBuffer::view() noexcept {
    return view(m_numFrames);
}

AudioBufferView AudioBuffer::view(std::size_t numFrames) noexcept {
    assert(numFrames <= m_numFrames);
    return {m_pointers.data(), m_pointers.size(), numFrames};
}

}  // namespace muffledduck::core
