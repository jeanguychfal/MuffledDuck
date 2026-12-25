#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <cstdint>
#include <vector>

namespace muffledduck::tempo {

/// The sound reduced to one sample out of D = max(1, rate / 12000), after a low-pass (the filter of ADR 0013, step 1).
/// Each reduced sample depends only on the sound around it. Keeps the part that was last asked for.
class ReducedSound {
public:
    ReducedSound(core::ISampleSource& sound, std::uint32_t sampleRate);

    [[nodiscard]] std::uint32_t decimation() const noexcept { return m_decimation; }

    /// The reduced samples [first, end), silence outside the sound. Valid until the next call. Throws what the sound
    /// throws, and then nothing has changed.
    [[nodiscard]] const float* range(std::int64_t first, std::int64_t end);

private:
    /// Appends the reduced samples [first, end) to `out`.
    void reduce(std::int64_t first, std::int64_t end, std::vector<float>& out);

    core::ISampleSource& m_sound;
    std::uint32_t m_decimation = 1;
    std::vector<float> m_lowPass;
    std::vector<float> m_samples;  ///< Those from m_first on.
    std::int64_t m_first = 0;
    std::vector<float> m_block;  ///< The sound around one extension.
    std::vector<float> m_more;   ///< The samples of one extension.
};

}  // namespace muffledduck::tempo
