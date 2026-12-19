#include "muffledduck/io/WavFile.hpp"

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

    std::uint16_t format = 0;
    std::uint16_t channels = 0;
    std::uint16_t bits = 0;
    std::uint32_t sampleRate = 0;
    const std::uint8_t* data = nullptr;
    std::size_t dataSize = 0;

    std::size_t pos = 12;
    while (pos + 8 <= bytes.size()) {
        const std::uint8_t* chunk = bytes.data() + pos;
        const std::size_t size = readU32(chunk + 4);
        const std::size_t available = bytes.size() - pos - 8;
        const std::size_t bodySize = size < available ? size : available;
        if (std::memcmp(chunk, "fmt ", 4) == 0 && bodySize >= 16) {
            format = readU16(chunk + 8);
            channels = readU16(chunk + 10);
            sampleRate = readU32(chunk + 12);
            bits = readU16(chunk + 22);
            if (format == kFormatExtensible && bodySize >= 26) {
                format = readU16(chunk + 32);  // first two bytes of the sub-format GUID
            }
        } else if (std::memcmp(chunk, "data", 4) == 0) {
            data = chunk + 8;
            dataSize = bodySize;
        }
        pos += 8 + size + (size & 1U);  // chunks are padded to even sizes
    }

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
