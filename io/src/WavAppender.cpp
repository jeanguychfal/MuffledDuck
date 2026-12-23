#include "muffledduck/io/WavAppender.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstring>
#include <limits>

#ifdef _WIN32
#include <io.h>
#include <share.h>
#else
#include <unistd.h>
#endif

namespace muffledduck::io {
namespace {

constexpr std::size_t kHeaderSize = 44;
constexpr std::size_t kBytesPerSample = 3;
// The whole file, pad byte included, stays below 2 GB: every offset then fits the `long` of fseek().
constexpr std::uint64_t kMaxFrames =
    (static_cast<std::uint64_t>(std::numeric_limits<std::int32_t>::max()) - kHeaderSize - 1U) / kBytesPerSample;
constexpr double kFullScale = 8388608.0;

void putU16(std::uint8_t* p, std::uint16_t v) {
    p[0] = static_cast<std::uint8_t>(v & 0xFFU);
    p[1] = static_cast<std::uint8_t>((v >> 8U) & 0xFFU);
}

void putU32(std::uint8_t* p, std::uint32_t v) {
    putU16(p, static_cast<std::uint16_t>(v & 0xFFFFU));
    putU16(p + 2, static_cast<std::uint16_t>(v >> 16U));
}

/// The inverse of the 24-bit decoding of readWav(). NaN becomes silence.
std::int32_t toPcm24(float sample) {
    const double scaled = static_cast<double>(sample) * kFullScale;
    if (std::isnan(scaled)) {
        return 0;
    }
    return static_cast<std::int32_t>(std::lround(std::clamp(scaled, -kFullScale, kFullScale - 1.0)));
}

std::FILE* openForWriting(const std::filesystem::path& path) {
#ifdef _WIN32
    // Others may read the file while it grows, but not write to it. _wfopen_s() would not let them read either.
    return _wfsopen(path.c_str(), L"wb", _SH_DENYWR);
#else
    return std::fopen(path.c_str(), "wb");
#endif
}

}  // namespace

void WavAppender::FileCloser::operator()(std::FILE* file) const noexcept { std::fclose(file); }

WavAppender::WavAppender(const std::filesystem::path& path, std::uint32_t sampleRate, Sync sync)
    : m_sampleRate(sampleRate), m_syncPolicy(sync) {
    if (sampleRate == 0 || sampleRate > std::numeric_limits<std::uint32_t>::max() / kBytesPerSample) {
        throw WavError("unsupported sample rate for " + path.string());
    }
    m_file.reset(openForWriting(path));
    if (!m_file) {
        throw WavError("cannot create " + path.string());
    }
    // Unbuffered: a write that returns has left the process, so a kill cannot lose it.
    if (std::setvbuf(m_file.get(), nullptr, _IONBF, 0) != 0) {
        throw WavError("cannot turn buffering off for " + path.string());
    }
    writeHeader(0);
    if (m_syncPolicy == Sync::EveryAppend) {
        this->sync();
    }
}

void WavAppender::append(std::span<const float> mono) {
    if (mono.size() > kMaxFrames - m_numFrames) {
        throw WavError("a WAV file cannot grow above 2 GB");
    }
    const std::uint64_t numFrames = m_numFrames + mono.size();

    m_bytes.clear();
    m_bytes.reserve(mono.size() * kBytesPerSample + 1U);
    for (const float sample : mono) {
        const std::uint32_t value = static_cast<std::uint32_t>(toPcm24(sample));
        m_bytes.push_back(static_cast<std::uint8_t>(value & 0xFFU));
        m_bytes.push_back(static_cast<std::uint8_t>((value >> 8U) & 0xFFU));
        m_bytes.push_back(static_cast<std::uint8_t>((value >> 16U) & 0xFFU));
    }
    // RIFF chunks have an even size. The next append writes over this pad byte.
    if ((numFrames * kBytesPerSample) % 2U != 0 && !mono.empty()) {
        m_bytes.push_back(0);
    }

    writeAt(kHeaderSize + m_numFrames * kBytesPerSample, m_bytes);
    writeHeader(numFrames);
    if (m_syncPolicy == Sync::EveryAppend) {
        sync();
    }
    m_numFrames = numFrames;
}

void WavAppender::writeAt(std::uint64_t offset, std::span<const std::uint8_t> bytes) {
    if (bytes.empty()) {
        return;
    }
    if (std::fseek(m_file.get(), static_cast<long>(offset), SEEK_SET) != 0 ||
        std::fwrite(bytes.data(), 1, bytes.size(), m_file.get()) != bytes.size()) {
        throw WavError("write failed");
    }
}

void WavAppender::writeHeader(std::uint64_t numFrames) {
    const std::uint32_t dataSize = static_cast<std::uint32_t>(numFrames * kBytesPerSample);
    std::array<std::uint8_t, kHeaderSize> header{};
    std::memcpy(header.data(), "RIFF", 4);
    putU32(header.data() + 4, 36U + dataSize + (dataSize & 1U));
    std::memcpy(header.data() + 8, "WAVEfmt ", 8);
    putU32(header.data() + 16, 16);  // size of the fmt chunk
    putU16(header.data() + 20, 1);   // PCM
    putU16(header.data() + 22, 1);   // mono
    putU32(header.data() + 24, m_sampleRate);
    putU32(header.data() + 28, m_sampleRate * static_cast<std::uint32_t>(kBytesPerSample));
    putU16(header.data() + 32, static_cast<std::uint16_t>(kBytesPerSample));
    putU16(header.data() + 34, 24);  // bits per sample
    std::memcpy(header.data() + 36, "data", 4);
    putU32(header.data() + 40, dataSize);
    writeAt(0, header);
}

void WavAppender::sync() {
#ifdef _WIN32
    const int result = _commit(_fileno(m_file.get()));
#else
    const int result = fsync(fileno(m_file.get()));
#endif
    if (result != 0) {
        throw WavError("sync failed");
    }
}

}  // namespace muffledduck::io
