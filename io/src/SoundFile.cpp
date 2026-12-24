#include "muffledduck/io/SoundStream.hpp"

#include "WavFormat.hpp"

#include <miniaudio.h>

#include <algorithm>
#include <array>
#include <cstring>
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

/// An MPEG layer III frame, from the 4 bytes of its header.
struct Mp3Frame {
    std::uint32_t stream;  ///< Version, layer and sample rate: the same in every frame of a file.
    std::uint32_t length;  ///< In bytes, header included.
};

/// Nothing: no such header. The "free" bit rate, which does not tell the length, counts as none.
std::optional<Mp3Frame> mp3FrameOf(const std::array<std::uint8_t, 4>& header) {
    const std::uint32_t version = (header[1] >> 3U) & 3U;  // 3: MPEG 1, 2: MPEG 2, 0: MPEG 2.5, 1: none
    const std::uint32_t layer = (header[1] >> 1U) & 3U;    // 1: layer III
    const std::uint32_t bitRateIndex = header[2] >> 4U;
    const std::uint32_t rateIndex = (header[2] >> 2U) & 3U;
    if (header[0] != 0xFF || (header[1] & 0xE0U) != 0xE0U || version == 1 || layer != 1 || bitRateIndex == 0 ||
        bitRateIndex == 15 || rateIndex == 3) {
        return std::nullopt;
    }
    constexpr std::array<std::uint32_t, 15> kMpeg1KBits{0,   32,  40,  48,  56,  64,  80, 96,
                                                        112, 128, 160, 192, 224, 256, 320};
    constexpr std::array<std::uint32_t, 15> kMpeg2KBits{0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};
    constexpr std::array<std::uint32_t, 3> kMpeg1Rates{44100, 48000, 32000};
    const bool mpeg1 = version == 3;
    const std::uint32_t bitRate = 1000U * (mpeg1 ? kMpeg1KBits : kMpeg2KBits)[bitRateIndex];
    const std::uint32_t sampleRate = kMpeg1Rates[rateIndex] >> (mpeg1 ? 0U : version == 2 ? 1U : 2U);
    const std::uint32_t padding = (header[2] >> 1U) & 1U;
    return Mp3Frame{(version << 4U) | (layer << 2U) | rateIndex, (mpeg1 ? 144U : 72U) * bitRate / sampleRate + padding};
}

/// The decoder finds frames by chance in programs and data files, and plays them as noise. So a file is only given to
/// it if, after any zero bytes, it starts with an ID3v2 tag, or with a frame that another one follows.
bool startsAsMp3(std::ifstream& in) {
    std::array<char, 4096> block{};
    std::streamoff start = 0;
    for (;;) {
        in.read(block.data(), block.size());
        const std::streamsize count = in.gcount();
        const std::streamsize zeros =
            std::find_if(block.begin(), block.begin() + count, [](char byte) { return byte != 0; }) - block.begin();
        start += zeros;
        if (zeros < count) {
            break;
        }
        if (!in) {
            return false;  // nothing but zeros
        }
    }
    const auto headerAt = [&in](std::streamoff position) {
        std::array<std::uint8_t, 4> header{};  // stays zero past the end, which is no frame
        in.clear();
        in.seekg(position);
        in.read(reinterpret_cast<char*>(header.data()), header.size());
        return header;
    };
    const std::array<std::uint8_t, 4> first = headerAt(start);
    if (std::memcmp(first.data(), "ID3", 3) == 0) {
        return true;
    }
    const std::optional<Mp3Frame> frame = mp3FrameOf(first);
    if (!frame) {
        return false;
    }
    const std::optional<Mp3Frame> next = mp3FrameOf(headerAt(start + frame->length));
    return next && next->stream == frame->stream;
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
        std::array<char, 4> magic{};
        m_files.file.read(magic.data(), magic.size());
        // The decoder of FLAC also reads it inside Ogg, which is not one of the formats.
        if (std::memcmp(magic.data(), "OggS", magic.size()) == 0) {
            return false;
        }
        rewind();
        const bool mp3Allowed = startsAsMp3(m_files.file);
        // Unknown: WAV, FLAC and MP3 are tried in turn on the content. Otherwise only that one.
        const bool opened = mp3Allowed ? initDecoder(ma_encoding_format_unknown)
                                       : initDecoder(ma_encoding_format_wav) || initDecoder(ma_encoding_format_flac);
        if (!opened) {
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
        // Frames read with an error are given. miniaudio does not promise to report it again: the sound may then just
        // end, and only the stated length shows that a part is missing.
        if (numRead == 0 && result != MA_SUCCESS && result != MA_AT_END) {
            throw SoundError(ma_result_description(result));
        }
        return static_cast<std::size_t>(numRead);
    }

private:
    void rewind() {
        m_files.file.clear();
        m_files.file.seekg(0);
    }

    /// The format, channels and rate of the file, in float. The name given to miniaudio has no ending, so that only the
    /// content counts.
    bool initDecoder(ma_encoding_format encoding) {
        rewind();
        ma_decoder_config config = ma_decoder_config_init(ma_format_f32, 0, 0);
        config.encodingFormat = encoding;
        return ma_decoder_init_vfs(&m_files, "sound", &config, &m_decoder) == MA_SUCCESS;
    }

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
