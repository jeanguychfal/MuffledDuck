#include "muffledduck/io/WavFile.hpp"

#include <algorithm>
#include <array>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <limits>
#include <vector>

namespace muffledduck::io {
namespace {

constexpr std::uint16_t kFormatPcm = 1;
constexpr std::uint16_t kFormatFloat = 3;
constexpr std::uint16_t kFormatExtensible = 0xFFFE;

std::uint32_t readU32(const std::uint8_t* p) {
    return static_cast<std::uint32_t>(p[0]) | (static_cast<std::uint32_t>(p[1]) << 8U) |
           (static_cast<std::uint32_t>(p[2]) << 16U) | (static_cast<std::uint32_t>(p[3]) << 24U);
}

std::uint16_t readU16(const std::uint8_t* p) {
    return static_cast<std::uint16_t>(p[0] | (p[1] << 8U));
}

void writeU32(std::ofstream& out, std::uint32_t v) {
    const std::array<char, 4> bytes{static_cast<char>(v & 0xFFU), static_cast<char>((v >> 8U) & 0xFFU),
                                    static_cast<char>((v >> 16U) & 0xFFU), static_cast<char>((v >> 24U) & 0xFFU)};
    out.write(bytes.data(), bytes.size());
}

void writeU16(std::ofstream& out, std::uint16_t v) {
    const std::array<char, 2> bytes{static_cast<char>(v & 0xFFU), static_cast<char>((v >> 8U) & 0xFFU)};
    out.write(bytes.data(), bytes.size());
}

struct SampleFormat {
    std::uint16_t format = 0;
    std::uint16_t channels = 0;
    std::uint16_t bits = 0;
    std::uint32_t sampleRate = 0;
};

/// `body` is the content of a "fmt " chunk, of at least 16 bytes.
SampleFormat readSampleFormat(const std::uint8_t* body, std::size_t size) {
    SampleFormat result{readU16(body), readU16(body + 2), readU16(body + 14), readU32(body + 4)};
    if (result.format == kFormatExtensible && size >= 26) {
        result.format = readU16(body + 24);  // first two bytes of the sub-format GUID
    }
    return result;
}

bool isSupported(std::uint16_t format, std::uint16_t bits) {
    return (format == kFormatFloat && bits == 32) || (format == kFormatPcm && (bits == 16 || bits == 24));
}

float decodeSample(const std::uint8_t* p, std::uint16_t format, std::uint16_t bits) {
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
        std::int32_t raw = static_cast<std::int32_t>(static_cast<std::uint32_t>(p[0]) | (static_cast<std::uint32_t>(p[1]) << 8U) |
                                             (static_cast<std::uint32_t>(p[2]) << 16U));
        if ((raw & 0x800000) != 0) {
            raw -= 0x1000000;
        }
        return static_cast<float>(raw) / 8388608.0f;
    }
    throw WavError("unsupported WAV sample format");
}

}  // namespace

WavData readWav(const std::filesystem::path& path) {
    std::ifstream in(path, std::ios::binary);
    if (!in) {
        throw WavError("cannot open " + path.string());
    }
    const std::vector<std::uint8_t> bytes{std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>()};
    if (bytes.size() < 12 || std::memcmp(bytes.data(), "RIFF", 4) != 0 || std::memcmp(bytes.data() + 8, "WAVE", 4) != 0) {
        throw WavError("not a RIFF/WAVE file: " + path.string());
    }

    SampleFormat fmt;
    const std::uint8_t* data = nullptr;
    std::size_t dataSize = 0;

    std::size_t pos = 12;
    while (pos + 8 <= bytes.size()) {
        const std::uint8_t* chunk = bytes.data() + pos;
        const std::size_t size = readU32(chunk + 4);
        const std::size_t available = bytes.size() - pos - 8;
        const std::size_t bodySize = size < available ? size : available;
        if (std::memcmp(chunk, "fmt ", 4) == 0 && bodySize >= 16) {
            fmt = readSampleFormat(chunk + 8, bodySize);
        } else if (std::memcmp(chunk, "data", 4) == 0) {
            data = chunk + 8;
            dataSize = bodySize;
        }
        pos += 8 + size + (size & 1U);  // chunks are padded to even sizes
    }

    const std::uint16_t format = fmt.format;
    const std::uint16_t channels = fmt.channels;
    const std::uint16_t bits = fmt.bits;
    const std::uint32_t sampleRate = fmt.sampleRate;
    if (channels == 0 || bits == 0 || sampleRate == 0 || data == nullptr) {
        throw WavError("missing fmt or data chunk in " + path.string());
    }

    const std::size_t bytesPerSample = bits / 8U;
    const std::size_t numFrames = dataSize / (bytesPerSample * channels);
    WavData result{core::AudioBuffer(channels, numFrames), static_cast<double>(sampleRate)};
    core::AudioBufferView view = result.buffer.view();
    for (std::size_t frame = 0; frame < numFrames; ++frame) {
        for (std::size_t ch = 0; ch < channels; ++ch) {
            view.channel(ch)[frame] = decodeSample(data + (frame * channels + ch) * bytesPerSample, format, bits);
        }
    }
    return result;
}

double readWavDuration(const std::filesystem::path& path) {
    std::ifstream in(path, std::ios::binary);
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

    SampleFormat fmt;
    bool hasData = false;
    std::uint64_t dataSize = 0;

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
            fmt = readSampleFormat(body.data(), length);
        } else if (std::memcmp(chunk.data(), "data", 4) == 0) {
            hasData = true;
            dataSize = bodySize;
        }
        pos += 8 + size + (size & 1U);
    }

    if (fmt.channels == 0 || fmt.sampleRate == 0 || !hasData) {
        throw WavError("missing fmt or data chunk in " + path.string());
    }
    if (!isSupported(fmt.format, fmt.bits)) {
        throw WavError("unsupported WAV sample format");
    }
    const std::uint64_t bytesPerFrame = std::uint64_t{fmt.bits / 8U} * fmt.channels;
    return static_cast<double>(dataSize / bytesPerFrame) / static_cast<double>(fmt.sampleRate);
}

void writeWav(const std::filesystem::path& path, core::AudioBuffer& buffer, double sampleRate) {
    const std::uint16_t channels = static_cast<std::uint16_t>(buffer.numChannels());
    const std::size_t dataBytes = buffer.numFrames() * channels * sizeof(float);
    if (channels == 0 || dataBytes > std::numeric_limits<std::uint32_t>::max() - 36U) {
        throw WavError("buffer cannot be written as WAV");
    }

    std::ofstream out(path, std::ios::binary);
    if (!out) {
        throw WavError("cannot write " + path.string());
    }
    const std::uint32_t rate = static_cast<std::uint32_t>(sampleRate);
    out.write("RIFF", 4);
    writeU32(out, static_cast<std::uint32_t>(36U + dataBytes));
    out.write("WAVEfmt ", 8);
    writeU32(out, 16);
    writeU16(out, kFormatFloat);
    writeU16(out, channels);
    writeU32(out, rate);
    writeU32(out, rate * channels * static_cast<std::uint32_t>(sizeof(float)));
    writeU16(out, static_cast<std::uint16_t>(channels * sizeof(float)));
    writeU16(out, 32);
    out.write("data", 4);
    writeU32(out, static_cast<std::uint32_t>(dataBytes));

    core::AudioBufferView view = buffer.view();
    for (std::size_t frame = 0; frame < buffer.numFrames(); ++frame) {
        for (std::size_t ch = 0; ch < channels; ++ch) {
            const float sample = view.channel(ch)[frame];
            std::array<char, sizeof(float)> raw{};
            std::memcpy(raw.data(), &sample, sizeof(float));
            out.write(raw.data(), raw.size());
        }
    }
    if (!out) {
        throw WavError("write failed: " + path.string());
    }
}

}  // namespace muffledduck::io
