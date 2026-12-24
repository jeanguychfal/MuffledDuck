#include "muffledduck/mix/MixSource.hpp"

#include <algorithm>
#include <exception>
#include <utility>

namespace muffledduck::mix {

MixSource::MixSource(std::vector<Sound> sounds) : m_sounds(std::move(sounds)) {}

std::uint64_t MixSource::numFrames() const noexcept {
    std::uint64_t end = 0;
    for (const Sound& sound : m_sounds) {
        end = std::max(end, sound.start + sound.source->numFrames());
    }
    return end;
}

void MixSource::read(std::uint64_t first, std::span<float> out) {
    std::fill(out.begin(), out.end(), 0.0f);
    for (std::size_t index = 0; index < m_sounds.size(); ++index) {
        const Sound& sound = m_sounds[index];
        const std::uint64_t from = std::max(first, sound.start);
        const std::uint64_t to = std::min<std::uint64_t>(first + out.size(), sound.start + sound.source->numFrames());
        if (from >= to) {
            continue;
        }
        m_block.resize(static_cast<std::size_t>(to - from));
        try {
            sound.source->read(from - sound.start, m_block);
        } catch (const std::exception& error) {
            throw SoundReadError(index, error.what());
        }
        const std::span<float> part = out.subspan(static_cast<std::size_t>(from - first), m_block.size());
        for (std::size_t i = 0; i < part.size(); ++i) {
            part[i] += m_block[i] * sound.gain;
        }
    }
}

}  // namespace muffledduck::mix
