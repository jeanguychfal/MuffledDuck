#include "muffledduck/bridge/EditHost.hpp"

#include "muffledduck/edit/Peaks.hpp"
#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/io/WavReader.hpp"

#include <algorithm>
#include <memory>
#include <span>
#include <stdexcept>
#include <utility>

namespace muffledduck::bridge {
namespace {

constexpr std::uint32_t kMinSampleRate = 8000;
constexpr std::uint32_t kMaxSampleRate = 192000;
constexpr std::uint64_t kSecondsPerBlock = 10;

/// Opens the file and checks what can be edited. The messages are logged: no path in them.
[[nodiscard]] edit::EditSession openSession(const std::filesystem::path& file, std::uint32_t& sampleRate) {
    std::unique_ptr<io::WavReader> reader = std::make_unique<io::WavReader>(file);
    sampleRate = reader->sampleRate();
    if (sampleRate < kMinSampleRate || sampleRate > kMaxSampleRate) {
        throw std::invalid_argument("sample rate outside 8000 to 192000 Hz");
    }
    if (reader->numFrames() == 0) {
        throw std::invalid_argument("no sound");
    }
    if (static_cast<double>(reader->numFrames()) > EditHost::kMaxSeconds * sampleRate) {
        throw std::invalid_argument("longer than 31 minutes");
    }
    return edit::EditSession(std::move(reader), static_cast<double>(sampleRate));
}

}  // namespace

EditHost::EditHost(const std::filesystem::path& file) : m_session(openSession(file, m_sampleRate)) {}

std::vector<float> EditHost::peaks() { return edit::peaksOf(m_session.sound(), kFramesPerPeak); }

std::vector<float> EditHost::apply(edit::EditKind kind, edit::FrameRange range) {
    if (!m_session.apply(kind, range)) {
        return {};
    }
    try {
        return peaks();
    } catch (...) {
        m_session.undo();
        throw;
    }
}

std::vector<float> EditHost::undo() {
    if (m_session.numEdits() == 0) {
        return {};
    }
    // Before the layer is removed: a file that cannot be read then changes nothing.
    std::vector<float> before = edit::peaksOf(m_session.soundAfter(m_session.numEdits() - 1), kFramesPerPeak);
    m_session.undo();
    return before;
}

void EditHost::write(edit::FrameRange range, const std::filesystem::path& file, bool durable) {
    core::ISampleSource& sound = m_session.sound();
    if (range.first > range.end || range.end > sound.numFrames()) {
        throw io::WavError("the part to write is not in the sound");
    }
    io::WavAppender out(file, m_sampleRate, io::WavAppender::Sync::OnRequest);
    const std::uint64_t blockFrames = kSecondsPerBlock * m_sampleRate;
    std::vector<float> block(static_cast<std::size_t>(std::min(blockFrames, range.end - range.first)));
    for (std::uint64_t first = range.first; first < range.end; first += block.size()) {
        const std::size_t count = static_cast<std::size_t>(std::min<std::uint64_t>(block.size(), range.end - first));
        const std::span<float> samples = std::span<float>(block).first(count);
        sound.read(first, samples);
        out.append(samples);
    }
    if (durable) {
        out.sync();
    }
}

}  // namespace muffledduck::bridge
