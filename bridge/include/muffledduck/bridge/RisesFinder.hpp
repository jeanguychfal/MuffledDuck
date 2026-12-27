#pragma once

#include "muffledduck/beat/Rises.hpp"
#include "muffledduck/core/ISampleSource.hpp"

#include <cstdint>
#include <exception>
#include <filesystem>
#include <memory>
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
    void open();
    void close() noexcept;

    std::filesystem::path m_file;
    std::uint32_t m_sampleRate = 0;
    std::uint64_t m_recordedFrames = 0;
    std::unique_ptr<core::ISampleSource> m_sound;  ///< Null before the first step and once closed.
    std::unique_ptr<beat::Rises> m_rises;          ///< Reads m_sound: after it, so that it is destroyed first.
    std::vector<float> m_values;
    int m_permille = 0;
    bool m_done = false;
    std::exception_ptr m_failure;
};

}  // namespace muffledduck::bridge
