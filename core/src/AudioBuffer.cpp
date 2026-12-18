#include "muffledduck/core/AudioBuffer.hpp"

#include <algorithm>
#include <cassert>

namespace muffledduck::core {

AudioBuffer::AudioBuffer(std::size_t numChannels, std::size_t numFrames) {
    resize(numChannels, numFrames);
}

void AudioBuffer::resize(std::size_t numChannels, std::size_t numFrames) {
    data_.assign(numChannels, std::vector<float>(numFrames, 0.0f));
    pointers_.resize(numChannels);
    for (std::size_t ch = 0; ch < numChannels; ++ch) {
        pointers_[ch] = data_[ch].data();
    }
    numFrames_ = numFrames;
}

void AudioBuffer::clear() noexcept {
    for (auto& channel : data_) {
        std::fill(channel.begin(), channel.end(), 0.0f);
    }
}

AudioBufferView AudioBuffer::view() noexcept {
    return view(numFrames_);
}

AudioBufferView AudioBuffer::view(std::size_t numFrames) noexcept {
    assert(numFrames <= numFrames_);
    return {pointers_.data(), pointers_.size(), numFrames};
}

}  // namespace muffledduck::core
