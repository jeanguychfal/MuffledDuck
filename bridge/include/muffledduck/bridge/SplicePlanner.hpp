#pragma once

#include "muffledduck/bridge/MixWriter.hpp"
#include "muffledduck/tempo/TempoSource.hpp"

#include <exception>
#include <memory>

namespace muffledduck::bridge {

/// The plan of one sound, ahead of when it is heard (ADR 0018). Any one thread. Not real-time: it blocks on the disk
/// and allocates. The file is open from the first step to the last.
class SplicePlanner {
public:
    /// Touches no file. start and levelDb are ignored. Throws std::invalid_argument: a rate outside 8000 to 192000 Hz,
    /// a tempo outside 70 to 150%.
    explicit SplicePlanner(MixWriter::Sound sound);

    /// Opens the file at the first call; plans 5 s of sound. True: complete, and the file is closed. Throws
    /// mix::SoundReadError, or std::invalid_argument for a plan of the sound that is wrong; the file is then closed.
    /// After true or a failure, every call gives the same answer and does nothing.
    [[nodiscard]] bool step();

    /// What is planned so far; empty for a plan that was refused.
    [[nodiscard]] const tempo::SplicePlan& splices() const noexcept;

private:
    void close() noexcept;

    MixWriter::Sound m_sound;                        ///< Its splices: what is planned, once m_source is closed.
    std::unique_ptr<tempo::TempoSource> m_source;    ///< Null before the first step and once closed.
    bool m_done = false;
    std::exception_ptr m_failure;
};

}  // namespace muffledduck::bridge
