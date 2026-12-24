#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <cstdint>
#include <memory>
#include <span>
#include <vector>

namespace muffledduck::mix {

/// A sound at a higher sample rate: same pitch, same speed. Holds one table and the block being read, never the sound.
/// Not real-time: read() allocates and reads the sound. One thread at a time.
class ResampledSource final : public core::ISampleSource {
public:
    /// Throws std::invalid_argument: no sound, a rate of 0, or toRate < fromRate.
    ResampledSource(std::unique_ptr<core::ISampleSource> sound, std::uint32_t fromRate, std::uint32_t toRate);

    /// round(frames * toRate / fromRate).
    [[nodiscard]] std::uint64_t numFrames() const noexcept override;

    void read(std::uint64_t first,
              std::span<float> out) override;  ///< Any order, same result. Throws what the sound throws.

private:
    /// Where an output frame is in the sound: the input frame at or before it, and the row of the table for the rest.
    struct Position {
        std::uint64_t frame = 0;
        std::uint64_t row = 0;
    };
    [[nodiscard]] Position positionOf(std::uint64_t outputFrame) const noexcept;

    std::unique_ptr<core::ISampleSource> m_sound;
    std::uint64_t m_step = 1;  ///< The input moves m_step / m_divisor frames per output frame: the reduced ratio.
    std::uint64_t m_divisor = 1;
    std::uint64_t m_numRows = 1;  ///< Positions between two input frames.
    std::vector<float> m_table;   ///< One row of weights per position.
    std::vector<float> m_block;   ///< The input of one read, zeros outside the sound.
};

}  // namespace muffledduck::mix
