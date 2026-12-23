#include "muffledduck/io/WavReader.hpp"

#include "WavFormat.hpp"

namespace muffledduck::io {

WavReader::WavReader(const std::filesystem::path& path) : m_file(path, std::ios::binary) {
    const WavLayout layout = readLayout(m_file, path);
    if (layout.format.channels != 1) {
        throw WavError("not a mono file: " + path.string());
    }
    m_dataOffset = layout.dataOffset;
    m_numFrames = layout.dataSize / (layout.format.bits / 8U);
    m_sampleRate = layout.format.sampleRate;
    m_format = layout.format.format;
    m_bits = layout.format.bits;
}

void WavReader::read(std::uint64_t first, std::span<float> out) {
    if (first > m_numFrames || out.size() > m_numFrames - first) {
        throw WavError("read past the end of the sound");
    }
    if (out.empty()) {
        return;
    }
    const std::size_t bytesPerSample = m_bits / 8U;
    m_bytes.resize(out.size() * bytesPerSample);
    m_file.clear();  // a read that failed must not make the next ones fail
    m_file.seekg(static_cast<std::streamoff>(m_dataOffset + first * bytesPerSample));
    if (!m_file.read(reinterpret_cast<char*>(m_bytes.data()), static_cast<std::streamsize>(m_bytes.size()))) {
        throw WavError("cannot read the samples");
    }
    for (std::size_t i = 0; i < out.size(); ++i) {
        out[i] = decodeSample(m_bytes.data() + i * bytesPerSample, m_format, m_bits);
    }
}

}  // namespace muffledduck::io
