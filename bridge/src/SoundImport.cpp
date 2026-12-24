#include "muffledduck/bridge/SoundImport.hpp"

#include "muffledduck/bridge/EditHost.hpp"

#include <algorithm>
#include <span>
#include <utility>

namespace muffledduck::bridge {
namespace {

/// More is no recording, and a step of 1 s of it would take too much memory.
constexpr std::uint32_t kMaxChannels = 8;
/// A sound of less than 1/20 s (0.05 s) is refused.
constexpr std::uint64_t kShortestPerSecond = 20;
/// Missing up to 1/2 s (0.5 s) is ordinary.
constexpr std::uint64_t kSmallLossPerSecond = 2;
/// Of the stated length, in tenths: less than this read is refused.
constexpr std::uint64_t kTenthsNeeded = 9;

std::uint64_t maxFrames(std::uint32_t sampleRate) {
    return static_cast<std::uint64_t>(EditHost::kMaxSeconds) * sampleRate;
}

}  // namespace

SoundImport::SoundImport(std::unique_ptr<io::ISoundStream> sound, std::filesystem::path target)
    : m_sound(std::move(sound)),
      m_target(std::move(target)),
      m_sampleRate(m_sound->sampleRate()),
      m_numChannels(m_sound->numChannels()),
      m_framesStated(m_sound->expectedFrames()) {}

SoundImport::Step SoundImport::step() {
    if (m_result != Step::More) {
        return m_result;
    }
    try {
        m_result = decodeOneSecond();
    } catch (const io::SoundError&) {
        m_result = Step::NotASound;
        close();
        throw;
    } catch (...) {
        m_result = Step::NotSaved;
        close();
        throw;
    }
    if (m_result != Step::More) {
        close();
    }
    return m_result;
}

std::optional<double> SoundImport::progress() const noexcept {
    if (m_framesStated == 0) {
        return std::nullopt;
    }
    return std::min(1.0, static_cast<double>(m_framesRead) / static_cast<double>(m_framesStated));
}

SoundImport::Step SoundImport::decodeOneSecond() {
    if (!m_out) {
        if (m_sampleRate < EditHost::kMinSampleRate || m_sampleRate > EditHost::kMaxSampleRate || m_numChannels == 0 ||
            m_numChannels > kMaxChannels) {
            return Step::NotASound;
        }
        if (m_framesStated > maxFrames(m_sampleRate)) {
            return Step::TooLong;
        }
        m_block.resize(std::size_t{m_sampleRate} * m_numChannels);
        m_out = std::make_unique<io::WavAppender>(m_target, m_sampleRate, io::WavAppender::Sync::OnRequest);
    }

    const std::size_t numFrames = fillBlock();
    if (m_framesRead + numFrames > maxFrames(m_sampleRate)) {
        return Step::TooLong;
    }

    m_mono.resize(numFrames);
    for (std::size_t frame = 0; frame < numFrames; ++frame) {
        double sum = 0.0;
        for (std::size_t channel = 0; channel < m_numChannels; ++channel) {
            sum += static_cast<double>(m_block[frame * m_numChannels + channel]);
        }
        m_mono[frame] = static_cast<float>(sum / m_numChannels);
    }
    m_out->append(m_mono);
    m_framesRead += numFrames;

    return numFrames == m_sampleRate ? Step::More : complete();
}

std::size_t SoundImport::fillBlock() {
    const std::span<float> block(m_block);
    std::size_t numFrames = 0;
    while (numFrames < m_sampleRate) {
        std::size_t count = 0;
        try {
            count = m_sound->read(block.subspan(numFrames * m_numChannels));
        } catch (const io::SoundError&) {
            // Damaged. With a stated length it is the end of the sound, and complete() counts what is missing.
            if (m_framesStated == 0) {
                throw;
            }
        }
        if (count == 0) {
            break;
        }
        numFrames += count;
    }
    return numFrames;
}

SoundImport::Step SoundImport::complete() {
    if (m_framesRead * kShortestPerSecond < m_sampleRate) {
        return Step::NotASound;
    }
    // The first that fits: little is missing, most is there, too much is missing.
    const std::uint64_t missing = m_framesStated > m_framesRead ? m_framesStated - m_framesRead : 0;
    if (missing * kSmallLossPerSecond > m_sampleRate) {
        if (m_framesRead * 10 < m_framesStated * kTenthsNeeded) {
            return Step::NotASound;
        }
        m_partlyRead = PartlyRead{m_framesRead, m_framesStated, m_sampleRate};
    }
    m_out->sync();
    return Step::Done;
}

void SoundImport::close() noexcept {
    m_out.reset();
    m_sound.reset();  // the source file too: the caller may delete a copy of it
}

}  // namespace muffledduck::bridge
