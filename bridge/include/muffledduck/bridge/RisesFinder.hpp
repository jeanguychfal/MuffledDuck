#pragma once

#include "muffledduck/beat/Rises.hpp"
#include "muffledduck/bridge/FileSteps.hpp"

#include <cstdint>
#include <filesystem>
#include <vector>

namespace muffledduck::bridge {

/// The rises of a recording, from which its beats are found. Worker thread, one at a time. The file is open from the
/// first step to the last. The contract is that of PitchFinder.
class RisesFinder {
public:
    /// Touches no file. The rate and the length are those of the track: a file that differs is refused.
    RisesFinder(std::filesystem::path file, std::uint32_t sampleRate, std::uint64_t recordedFrames);

    /// Takes 5 s of sound. True: done, and the file is closed. Throws WavError (also: changed), std::system_error,
    /// std::invalid_argument; the file is then closed. No path in its own messages. After true or a failure, every call
    /// gives the same answer and does nothing.
    [[nodiscard]] bool step();

    /// 0 to 999 while it goes on, never back; 1000 once done.
    [[nodiscard]] int permille() const noexcept;

    /// beat::Rises::values() of the file. After step() gave true.
    [[nodiscard]] const std::vector<float>& values() const noexcept { return m_values; }

private:
    FileSteps<beat::Rises> m_steps;
    std::vector<float> m_values;
};

}  // namespace muffledduck::bridge
