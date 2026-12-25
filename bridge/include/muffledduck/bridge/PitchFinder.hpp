#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/tune/PitchAnalysis.hpp"
#include "muffledduck/tune/PitchMap.hpp"

#include <cstdint>
#include <exception>
#include <filesystem>
#include <memory>

namespace muffledduck::bridge {

/// The notes of a recording. Worker thread, one at a time. The file is open from the first step to the last.
class PitchFinder {
public:
    /// Touches no file. The rate and the length are those of the track: a file that differs is refused.
    PitchFinder(std::filesystem::path file, std::uint32_t sampleRate, std::uint64_t recordedFrames);

    /// True: done, and the file is closed. Throws WavError (also: changed), std::system_error, std::invalid_argument;
    /// the file is then closed. No path in its own messages. After true or a failure, every call gives the same answer
    /// and does nothing.
    [[nodiscard]] bool step();

    /// 0 to 999 while it goes on, never back; 1000 once done.
    [[nodiscard]] int permille() const noexcept;

    /// After step() gave true.
    [[nodiscard]] const tune::PitchMap& map() const noexcept { return m_map; }

private:
    void open();
    void close() noexcept;

    std::filesystem::path m_file;
    std::uint32_t m_sampleRate = 0;
    std::uint64_t m_recordedFrames = 0;
    std::unique_ptr<core::ISampleSource> m_sound;    ///< Null before the first step and once closed.
    std::unique_ptr<tune::PitchAnalysis> m_analysis;  ///< Reads m_sound: after it, so that it is destroyed first.
    tune::PitchMap m_map;
    int m_permille = 0;
    bool m_done = false;
    std::exception_ptr m_failure;
};

}  // namespace muffledduck::bridge
