#pragma once

// The reading of the WAV format, shared by WavFile.cpp and WavReader.cpp. Private to io.

#include "muffledduck/io/WavFile.hpp"

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>

namespace muffledduck::io {

inline constexpr std::uint16_t kFormatPcm = 1;
inline constexpr std::uint16_t kFormatFloat = 3;
inline constexpr std::uint16_t kFormatExtensible = 0xFFFE;

inline std::uint32_t readU32(const std::uint8_t* p) {
    return static_cast<std::uint32_t>(p[0]) | (static_cast<std::uint32_t>(p[1]) << 8U) |
           (static_cast<std::uint32_t>(p[2]) << 16U) | (static_cast<std::uint32_t>(p[3]) << 24U);
}

inline std::uint16_t readU16(const std::uint8_t* p) { return static_cast<std::uint16_t>(p[0] | (p[1] << 8U)); }

struct SampleFormat {
    std::uint16_t format = 0;
    std::uint16_t channels = 0;
    std::uint16_t bits = 0;
    std::uint32_t sampleRate = 0;
};

/// `body` is the content of a "fmt " chunk, of at least 16 bytes.
inline SampleFormat readSampleFormat(const std::uint8_t* body, std::size_t size) {
    SampleFormat result{readU16(body), readU16(body + 2), readU16(body + 14), readU32(body + 4)};
    if (result.format == kFormatExtensible && size >= 26) {
        result.format = readU16(body + 24);  // first two bytes of the sub-format GUID
    }
    return result;
}

inline bool isSupported(std::uint16_t format, std::uint16_t bits) {
    return (format == kFormatFloat && bits == 32) || (format == kFormatPcm && (bits == 16 || bits == 24));
}

inline float decodeSample(const std::uint8_t* p, std::uint16_t format, std::uint16_t bits) {
    if (format == kFormatFloat && bits == 32) {
        float value = 0.0f;
        std::memcpy(&value, p, sizeof(value));
        return value;
    }
    if (format == kFormatPcm && bits == 16) {
        const std::int16_t value = static_cast<std::int16_t>(readU16(p));
        return static_cast<float>(value) / 32768.0f;
    }
    if (format == kFormatPcm && bits == 24) {
        std::int32_t raw =
            static_cast<std::int32_t>(static_cast<std::uint32_t>(p[0]) | (static_cast<std::uint32_t>(p[1]) << 8U) |
                                      (static_cast<std::uint32_t>(p[2]) << 16U));
        if ((raw & 0x800000) != 0) {
            raw -= 0x1000000;
        }
        return static_cast<float>(raw) / 8388608.0f;
    }
    throw WavError("unsupported WAV sample format");
}

/// What the chunk headers of a file say.
struct WavLayout {
    SampleFormat format;
    std::uint64_t dataOffset = 0;  ///< Of the content of the data chunk.
    std::uint64_t dataSize = 0;    ///< Only what is present in the file.
    std::uint64_t statedSize = 0;  ///< Of the data chunk, as its header writes it.
};

/// Reads the chunk headers only, seeking over the samples. `in` is `path`, just opened in binary mode.
/// Throws WavError if it is not a WAV file that readWav() can read.
inline WavLayout readLayout(std::ifstream& in, const std::filesystem::path& path) {
    if (!in) {
        throw WavError("cannot open " + path.string());
    }
    std::array<std::uint8_t, 12> riff{};
    if (!in.read(reinterpret_cast<char*>(riff.data()), riff.size()) || std::memcmp(riff.data(), "RIFF", 4) != 0 ||
        std::memcmp(riff.data() + 8, "WAVE", 4) != 0) {
        throw WavError("not a RIFF/WAVE file: " + path.string());
    }
    in.seekg(0, std::ios::end);
    const std::uint64_t fileSize = static_cast<std::uint64_t>(in.tellg());

    WavLayout layout;
    bool hasData = false;

    std::uint64_t pos = riff.size();
    while (pos + 8 <= fileSize) {
        std::array<std::uint8_t, 8> chunk{};
        in.seekg(static_cast<std::streamoff>(pos));
        if (!in.read(reinterpret_cast<char*>(chunk.data()), chunk.size())) {
            throw WavError("cannot read " + path.string());
        }
        const std::uint64_t size = readU32(chunk.data() + 4);
        const std::uint64_t bodySize = std::min(size, fileSize - pos - 8);
        if (std::memcmp(chunk.data(), "fmt ", 4) == 0 && bodySize >= 16) {
            std::array<std::uint8_t, 26> body{};
            const std::size_t length = static_cast<std::size_t>(std::min<std::uint64_t>(bodySize, body.size()));
            if (!in.read(reinterpret_cast<char*>(body.data()), static_cast<std::streamsize>(length))) {
                throw WavError("cannot read " + path.string());
            }
            layout.format = readSampleFormat(body.data(), length);
        } else if (std::memcmp(chunk.data(), "data", 4) == 0) {
            hasData = true;
            layout.dataOffset = pos + 8;
            layout.dataSize = bodySize;
            layout.statedSize = size;
        }
        pos += 8 + size + (size & 1U);  // chunks are padded to even sizes
    }

    if (layout.format.channels == 0 || layout.format.sampleRate == 0 || !hasData) {
        throw WavError("missing fmt or data chunk in " + path.string());
    }
    if (!isSupported(layout.format.format, layout.format.bits)) {
        throw WavError("unsupported WAV sample format");
    }
    return layout;
}

}  // namespace muffledduck::io
