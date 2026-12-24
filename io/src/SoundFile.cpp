#include "muffledduck/io/SoundStream.hpp"

#include "WavFormat.hpp"

#include <miniaudio.h>

#include <exception>
#include <optional>

namespace muffledduck::io {
namespace {

/// Some programs write a size from here on when they do not know where the sound ends, up to 0xFFFFFFFF.
constexpr std::uint64_t kUnknownWavSize = 0x7FFFF000;

/// The one file of a decoder, as the file system that miniaudio asks for. Through it, the path is a
/// std::filesystem::path (any name on Windows), the file's ending is never looked at, and the decoder can ask where it
/// is, which it needs to correct the length of a WAV cut short.
struct FileSystem {
    ma_vfs_callbacks callbacks{};  ///< First: miniaudio gets a pointer to the whole struct.
    std::ifstream file;
};

FileSystem& fileSystemOf(ma_vfs* vfs) { return *static_cast<FileSystem*>(vfs); }

// The callbacks are called by C code: nothing here throws (an ifstream does not, unless asked to).

ma_result onOpen(ma_vfs* vfs, const char* /*name*/, ma_uint32 /*mode*/, ma_vfs_file* file) {
    *file = vfs;  // opened by openSoundFile; anything not null
    return MA_SUCCESS;
}

ma_result onClose(ma_vfs* /*vfs*/, ma_vfs_file /*file*/) { return MA_SUCCESS; }

ma_result onRead(ma_vfs* vfs, ma_vfs_file /*file*/, void* out, size_t size, size_t* numRead) {
    std::ifstream& in = fileSystemOf(vfs).file;
    in.clear();
    in.read(static_cast<char*>(out), static_cast<std::streamsize>(size));
    const std::size_t count = static_cast<std::size_t>(in.gcount());
    if (numRead != nullptr) {
        *numRead = count;
    }
    if (in.bad()) {
        return MA_IO_ERROR;
    }
    return count == 0 && size != 0 ? MA_AT_END : MA_SUCCESS;
}

ma_result onSeek(ma_vfs* vfs, ma_vfs_file /*file*/, ma_int64 offset, ma_seek_origin origin) {
    std::ifstream& in = fileSystemOf(vfs).file;
    in.clear();
    const std::ios::seekdir from = origin == ma_seek_origin_start     ? std::ios::beg
                                   : origin == ma_seek_origin_current ? std::ios::cur
                                                                      : std::ios::end;
    in.seekg(static_cast<std::streamoff>(offset), from);
    return in ? MA_SUCCESS : MA_BAD_SEEK;
}

ma_result onTell(ma_vfs* vfs, ma_vfs_file /*file*/, ma_int64* cursor) {
    std::ifstream& in = fileSystemOf(vfs).file;
    in.clear();
    const std::streamoff position = in.tellg();
    if (position < 0) {
        return MA_BAD_SEEK;
    }
    *cursor = position;
    return MA_SUCCESS;
}

/// The length that the header of a 16-bit, 24-bit or float WAV states, even if less is there. 0: it states none.
/// Nothing: the file is not such a WAV.
std::optional<std::uint64_t> statedWavFrames(const std::filesystem::path& file) {
    try {
        std::ifstream in(file, std::ios::binary);
        const WavLayout layout = readLayout(in, file);
        const std::uint64_t stated = layout.statedSize;
        if (stated >= kUnknownWavSize && stated > layout.dataSize) {
            return 0;
        }
        return stated / (std::uint64_t{layout.format.channels} * (layout.format.bits / 8U));
    } catch (const std::exception&) {  // WavError, or a name that its message cannot hold
        return std::nullopt;
    }
}

class DecodedFile final : public ISoundStream {
public:
    DecodedFile() {
        m_files.callbacks.onOpen = &onOpen;
        m_files.callbacks.onClose = &onClose;
        m_files.callbacks.onRead = &onRead;
        m_files.callbacks.onSeek = &onSeek;
        m_files.callbacks.onTell = &onTell;
    }

    ~DecodedFile() override {
        if (m_open) {
            ma_decoder_uninit(&m_decoder);
        }
    }

    // The decoder holds a pointer to m_files.
    DecodedFile(const DecodedFile&) = delete;
    DecodedFile& operator=(const DecodedFile&) = delete;

    bool open(const std::filesystem::path& file) {
        m_files.file.open(file, std::ios::binary);
        if (!m_files.file) {
            return false;
        }
        // The format, channels and rate of the file, in float. The name given here has no ending: WAV, FLAC and MP3
        // are tried in turn on the content.
        const ma_decoder_config config = ma_decoder_config_init(ma_format_f32, 0, 0);
        if (ma_decoder_init_vfs(&m_files, "sound", &config, &m_decoder) != MA_SUCCESS) {
            return false;
        }
        m_open = true;
        ma_format format = ma_format_unknown;
        if (ma_decoder_get_data_format(&m_decoder, &format, &m_numChannels, &m_sampleRate, nullptr, 0) != MA_SUCCESS ||
            m_numChannels == 0 || m_sampleRate == 0) {
            return false;
        }
        const std::optional<std::uint64_t> wavFrames = statedWavFrames(file);
        if (wavFrames) {
            m_expectedFrames = *wavFrames;
        } else {
            ma_uint64 length = 0;
            if (ma_decoder_get_length_in_pcm_frames(&m_decoder, &length) == MA_SUCCESS) {
                m_expectedFrames = length;
            }
        }
        return true;
    }

    [[nodiscard]] std::uint32_t sampleRate() const noexcept override { return m_sampleRate; }
    [[nodiscard]] std::uint32_t numChannels() const noexcept override { return m_numChannels; }
    [[nodiscard]] std::uint64_t expectedFrames() const noexcept override { return m_expectedFrames; }

    [[nodiscard]] std::size_t read(std::span<float> interleaved) override {
        const ma_uint64 capacity = interleaved.size() / m_numChannels;
        if (capacity == 0) {
            return 0;
        }
        ma_uint64 numRead = 0;
        const ma_result result = ma_decoder_read_pcm_frames(&m_decoder, interleaved.data(), capacity, &numRead);
        // Frames read before an error are given now; the error comes back with the next read.
        if (numRead == 0 && result != MA_SUCCESS && result != MA_AT_END) {
            throw SoundError(ma_result_description(result));
        }
        return static_cast<std::size_t>(numRead);
    }

private:
    FileSystem m_files;  ///< Before the decoder, which reads through it until it is closed.
    ma_decoder m_decoder{};
    bool m_open = false;
    ma_uint32 m_numChannels = 0;
    ma_uint32 m_sampleRate = 0;
    std::uint64_t m_expectedFrames = 0;
};

}  // namespace

std::unique_ptr<ISoundStream> openSoundFile(const std::filesystem::path& file) {
    std::unique_ptr<DecodedFile> sound = std::make_unique<DecodedFile>();
    if (!sound->open(file)) {
        return nullptr;
    }
    return sound;
}

}  // namespace muffledduck::io
