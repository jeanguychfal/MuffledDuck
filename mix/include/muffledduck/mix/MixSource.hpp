#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <cstddef>
#include <cstdint>
#include <memory>
#include <span>
#include <stdexcept>
#include <string>
#include <vector>

namespace muffledduck::mix {

/// A sound of the mix could not be read. The message is that of its cause: it can hold a path.
class SoundReadError : public std::runtime_error {
public:
    SoundReadError(std::size_t index, const std::string& cause) : std::runtime_error(cause), m_index(index) {}

    /// Of the sound, in the list given to MixSource.
    [[nodiscard]] std::size_t index() const noexcept { return m_index; }

private:
    std::size_t m_index;
};

/// The sum of sounds of one sample rate, each with its start and gain. Not limited: it can pass 1.
/// Not real-time: read() allocates and reads the sounds. One thread at a time.
class MixSource final : public core::ISampleSource {
public:
    struct Sound {
        std::unique_ptr<core::ISampleSource> source;  ///< Never null.
        std::uint64_t start = 0;                      ///< In frames of the mix.
        float gain = 1.0f;
    };

    explicit MixSource(std::vector<Sound> sounds);

    [[nodiscard]] std::uint64_t numFrames() const noexcept override;  ///< The end of the last one.

    void read(std::uint64_t first,
              std::span<float> out) override;  ///< Silence where there is no sound. Throws SoundReadError.

private:
    std::vector<Sound> m_sounds;
    std::vector<float> m_block;  ///< What one sound gives to one read.
};

}  // namespace muffledduck::mix
