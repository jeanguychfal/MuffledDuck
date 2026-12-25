#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/tune/PitchMap.hpp"

#include <cstdint>
#include <memory>

namespace muffledduck::tune {

/// Finds the notes of a sound, by steps. One thread at a time. Not real-time.
class PitchAnalysis {
public:
    /// `sound` outlives it. Throws std::invalid_argument: a rate outside 8000 to 192000 Hz.
    PitchAnalysis(core::ISampleSource& sound, std::uint32_t sampleRate);
    ~PitchAnalysis();
    PitchAnalysis(const PitchAnalysis&) = delete;
    PitchAnalysis& operator=(const PitchAnalysis&) = delete;

    /// One second of frames, the path, or one run of at most 10 s. True: done, and later calls do nothing.
    /// Throws what read() throws.
    [[nodiscard]] bool step();

    /// 0 to 1, never back. 0.8 x frames done, then 0.8 + 0.2 x place in the sound.
    [[nodiscard]] float progress() const noexcept;

    /// After step() gave true.
    [[nodiscard]] const PitchMap& map() const noexcept;

private:
    struct State;
    std::unique_ptr<State> m_state;
};

}  // namespace muffledduck::tune
