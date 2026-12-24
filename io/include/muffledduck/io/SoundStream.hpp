#pragma once

#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <memory>
#include <span>
#include <stdexcept>

namespace muffledduck::io {

class SoundError : public std::runtime_error {
public:
    using std::runtime_error::runtime_error;
};

/// A sound read once, from its start to its end. Not real-time: it blocks on the disk and allocates. One thread at a
/// time.
class ISoundStream {
public:
    virtual ~ISoundStream() = default;
    [[nodiscard]] virtual std::uint32_t sampleRate() const noexcept = 0;
    [[nodiscard]] virtual std::uint32_t numChannels() const noexcept = 0;
    /// What the file states, even if less is there (WAV: its header). 0: it does not.
    [[nodiscard]] virtual std::uint64_t expectedFrames() const noexcept = 0;
    /// Interleaved, as many whole frames as fit. Returns their number; 0: the end. Throws SoundError: damaged.
    [[nodiscard]] virtual std::size_t read(std::span<float> interleaved) = 0;
};

/// WAV, MP3 or FLAC, by its content. Null: none of these, or not readable. In the target md_io_sound
/// (muffledduck::io_sound).
[[nodiscard]] std::unique_ptr<ISoundStream> openSoundFile(const std::filesystem::path& file);

}  // namespace muffledduck::io
