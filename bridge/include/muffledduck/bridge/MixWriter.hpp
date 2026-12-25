#pragma once

#include "muffledduck/edit/EditedSound.hpp"
#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/mix/MixSource.hpp"
#include "muffledduck/tune/PitchMap.hpp"
#include "muffledduck/tune/TunedSource.hpp"

#include <cstdint>
#include <exception>
#include <filesystem>
#include <limits>
#include <memory>
#include <vector>

namespace muffledduck::bridge {

/// The part of a mix that is written, in frames of the mix, without `end`. An end past the last sound means the last
/// sound's. MixWriter::Range: outside the class, so that the constructor can have it as a default.
struct MixRange {
    std::uint64_t first = 0;
    std::uint64_t end = std::numeric_limits<std::uint64_t>::max();
};

/// Works out a mix and writes it as a 24-bit mono WAV, turned down as a whole if it would pass the maximum (ADR 0011).
/// Not real-time: it blocks on the disk and allocates. One thread at a time.
class MixWriter {
public:
    enum class Step { More, Done };

    struct Sound {
        std::filesystem::path file;
        std::uint32_t sampleRate = 0;  ///< As when it was added: a file that differs is refused.
        std::uint64_t numFrames = 0;   ///< As sampleRate.
        std::uint64_t start = 0;       ///< In frames of the mix.
        float levelDb = 0.0f;
        std::vector<edit::Edit> edits{};  ///< Of the file, the first one first. Refused: mix::SoundReadError.
        std::shared_ptr<const tune::PitchMap> pitch{};  ///< Null: not tuned. Tuned under the edits.
        std::vector<tune::NoteMove> moves{};  ///< One for each note of `pitch`. Refused by TunedSource:
                                              ///< mix::SoundReadError.
    };

    using Range = MixRange;

    /// Touches no file. Throws std::invalid_argument: no sounds, a rate outside 8000 to 192000 Hz or above sampleRate.
    MixWriter(std::vector<Sound> sounds, std::uint32_t sampleRate, std::filesystem::path target, bool durable,
              Range range = {});

    /// The first opens the files; each works out 1 s of the mix. Done: complete, synced if durable, every file closed.
    /// Throws mix::SoundReadError (also: missing, not mono, changed), or WavError or std::system_error: the target. All
    /// files are then closed, and the caller deletes the target. After Done or a failure, every call gives the same
    /// answer and does nothing. An empty range is known once the files are open: std::invalid_argument, and no target.
    [[nodiscard]] Step step();

    /// After Done: 0, or by how many dB the mix was turned down.
    [[nodiscard]] float turnedDownDb() const noexcept { return m_turnedDownDb; }

private:
    /// Direct: written as it is. Measure: it does not fit, only its loudest point is looked for. TurnedDown: written
    /// again, from the start.
    enum class Pass { Direct, Measure, TurnedDown };

    void open();
    [[nodiscard]] Step workOneSecond();
    /// Keeps the loudest point of m_block. False: 24 bits cannot hold it.
    [[nodiscard]] bool measure() noexcept;
    void createTarget();
    void close() noexcept;

    std::vector<Sound> m_sounds;
    std::uint32_t m_sampleRate = 0;
    std::filesystem::path m_target;
    bool m_durable = false;
    Range m_range;  ///< Once open, its end is not past the last sound.

    std::unique_ptr<mix::MixSource> m_mix;   ///< Null before the first step and once closed.
    std::unique_ptr<io::WavAppender> m_out;  ///< Null also while measuring.
    std::vector<float> m_block;              ///< 1 s of the mix.
    std::uint64_t m_position = 0;            ///< In frames of the mix, from m_range.first on.
    Pass m_pass = Pass::Direct;
    float m_loudest = 0.0f;
    float m_gain = 1.0f;  ///< Of the whole mix, in Pass::TurnedDown.
    float m_turnedDownDb = 0.0f;
    bool m_done = false;
    std::exception_ptr m_failure;
};

}  // namespace muffledduck::bridge
