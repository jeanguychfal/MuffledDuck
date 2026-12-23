#include "muffledduck/io/WavFile.hpp"

#include "WavFormat.hpp"

#include <array>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <limits>
#include <vector>

namespace muffledduck::io {
namespace {

void writeU32(std::ofstream& out, std::uint32_t v) {
    const std::array<char, 4> bytes{static_cast<char>(v & 0xFFU), static_cast<char>((v >> 8U) & 0xFFU),
                                    static_cast<char>((v >> 16U) & 0xFFU), static_cast<char>((v >> 24U) & 0xFFU)};
    out.write(bytes.data(), bytes.size());
}

void writeU16(std::ofstream& out, std::uint16_t v) {
    const std::array<char, 2> bytes{static_cast<char>(v & 0xFFU), static_cast<char>((v >> 8U) & 0xFFU)};
    out.write(bytes.data(), bytes.size());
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
    const WavLayout layout = readLayout(in, path);
    const std::uint64_t bytesPerFrame = std::uint64_t{layout.format.bits / 8U} * layout.format.channels;
    return static_cast<double>(layout.dataSize / bytesPerFrame) / static_cast<double>(layout.format.sampleRate);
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
