#pragma once

#include "muffledduck/io/SoundStream.hpp"
#include "muffledduck/io/WavAppender.hpp"

#include <cstdint>
#include <filesystem>
#include <memory>
#include <optional>
#include <vector>

namespace muffledduck::bridge {

/// A sound written as a mono 24-bit WAV, by steps, so that it can be given up between two of them. Not real-time: it
/// blocks on the disk and allocates. One thread at a time.
class SoundImport {
public:
    /// NotSaved is never returned by step(): it is what a WavError means.
    enum class Step { More, Done, NotASound, TooLong, NotSaved };

    /// `sound` is not null. `target` is created, or replaced, by the first step().
    SoundImport(std::unique_ptr<io::ISoundStream> sound, std::filesystem::path target);

    /// Decodes and writes 1 s of sound. Done: complete and synced. After anything but More, the target is closed, and
    /// the caller deletes it unless Done. Throws SoundError (NotASound) or WavError (NotSaved). After the last step,
    /// every call gives the same answer and does nothing.
    [[nodiscard]] Step step();

    struct PartlyRead {
        std::uint64_t framesRead;
        std::uint64_t framesStated;
        std::uint32_t sampleRate;
    };

    /// After Done: nothing if the sound is complete, or if its length is not stated.
    [[nodiscard]] std::optional<PartlyRead> partlyRead() const noexcept { return m_partlyRead; }

    /// 0 to 1. Nothing if the length is not known.
    [[nodiscard]] std::optional<double> progress() const noexcept;

private:
    [[nodiscard]] Step decodeOneSecond();
    /// The number of frames decoded into m_block: less than 1 s only at the end of the sound.
    [[nodiscard]] std::size_t fillBlock();
    [[nodiscard]] Step complete();
    void close() noexcept;

    std::unique_ptr<io::ISoundStream> m_sound;  ///< Null once closed.
    std::filesystem::path m_target;
    std::unique_ptr<io::WavAppender> m_out;  ///< Null before the first step and once closed.
    std::uint32_t m_sampleRate = 0;
    std::uint32_t m_numChannels = 0;
    std::uint64_t m_framesStated = 0;
    std::uint64_t m_framesRead = 0;
    std::vector<float> m_block;  ///< 1 s, interleaved.
    std::vector<float> m_mono;
    std::optional<PartlyRead> m_partlyRead;
    Step m_result = Step::More;
};

}  // namespace muffledduck::bridge
