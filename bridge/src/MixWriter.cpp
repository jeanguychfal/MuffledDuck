#include "muffledduck/bridge/MixWriter.hpp"

#include "FiniteSound.hpp"
#include "muffledduck/bridge/TrackSound.hpp"
#include "muffledduck/core/Decibels.hpp"
#include "muffledduck/io/WavReader.hpp"
#include "muffledduck/mix/ResampledSource.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <new>
#include <stdexcept>
#include <utility>

namespace muffledduck::bridge {
namespace {

/// The largest sample of 24 bits; the smallest is -1.
constexpr float kHighest = 8388607.0f / 8388608.0f;
/// The loudest point of a mix that was turned down.
constexpr float kTurnedDownPeak = 0.99f;

bool isUsable(std::uint32_t sampleRate) { return sampleRate >= kMinSampleRate && sampleRate <= kMaxSampleRate; }

}  // namespace

MixWriter::MixWriter(std::vector<Sound> sounds, std::uint32_t sampleRate, std::filesystem::path target, bool durable,
                     Range range)
    : m_sounds(std::move(sounds)),
      m_sampleRate(sampleRate),
      m_target(std::move(target)),
      m_durable(durable),
      m_range(range),
      m_position(range.first) {
    if (m_sounds.empty() || !isUsable(m_sampleRate)) {
        throw std::invalid_argument("a mix needs sounds and a sample rate from 8000 to 192000 Hz");
    }
    for (const Sound& sound : m_sounds) {
        if (!isUsable(sound.sampleRate) || sound.sampleRate > m_sampleRate) {
            throw std::invalid_argument("a sound of a mix has a sample rate from 8000 Hz to that of the mix");
        }
    }
}

MixWriter::Step MixWriter::step() {
    if (m_failure) {
        std::rethrow_exception(m_failure);
    }
    if (m_done) {
        return Step::Done;
    }
    try {
        if (!m_mix) {
            open();
        }
        return workOneSecond();
    } catch (...) {
        m_failure = std::current_exception();
        close();
        throw;
    }
}

void MixWriter::open() {
    std::vector<mix::MixSource::Sound> sources;
    sources.reserve(m_sounds.size());
    for (std::size_t index = 0; index < m_sounds.size(); ++index) {
        const Sound& sound = m_sounds[index];
        std::unique_ptr<core::ISampleSource> source;
        try {
            std::unique_ptr<io::WavReader> reader = std::make_unique<io::WavReader>(sound.file);
            if (reader->sampleRate() != sound.sampleRate || reader->numFrames() != sound.numFrames) {
                throw io::WavError("the file has changed");
            }
            source = std::make_unique<FiniteSound>(std::move(reader));
            // Under the edits: they cut and fade a sound that is in tune (ADR 0013).
            if (sound.pitch) {
                source = std::make_unique<tune::TunedSource>(std::move(source), *sound.pitch, sound.moves);
            }
            source = edit::editedSound(std::move(source), sound.sampleRate, sound.edits);
        } catch (const std::bad_alloc&) {
            throw;  // not the sound's fault
        } catch (const std::exception& error) {
            throw mix::SoundReadError(index, error.what());
        }
        // Never at the same rate: it filters, and the sound must stay as it is.
        if (sound.sampleRate != m_sampleRate) {
            source = std::make_unique<mix::ResampledSource>(std::move(source), sound.sampleRate, m_sampleRate);
        }
        sources.push_back({std::move(source), sound.start, core::dbToGain(sound.levelDb)});
    }
    m_mix = std::make_unique<mix::MixSource>(std::move(sources));
    m_range.end = std::min(m_range.end, m_mix->numFrames());
    if (m_range.first >= m_range.end) {
        throw std::invalid_argument("nothing to write in this range");
    }
    createTarget();
}

MixWriter::Step MixWriter::workOneSecond() {
    const std::uint64_t end = m_range.end;
    m_block.resize(static_cast<std::size_t>(std::min<std::uint64_t>(m_sampleRate, end - m_position)));
    m_mix->read(m_position, m_block);
    m_position += m_block.size();
    // Sums and conversions of huge floats can pass to infinity. One would hide the loudest point, or silence the mix.
    std::replace_if(m_block.begin(), m_block.end(), [](float sample) { return !std::isfinite(sample); }, 0.0f);

    if (m_pass == Pass::TurnedDown) {
        for (float& sample : m_block) {
            sample *= m_gain;
        }
    } else if (!measure() && m_pass == Pass::Direct) {
        m_pass = Pass::Measure;
        m_out.reset();  // what is written is of no use
    }
    if (m_out) {
        m_out->append(m_block);
    }
    if (m_position < end) {
        return Step::More;
    }

    if (m_pass == Pass::Measure) {
        m_pass = Pass::TurnedDown;
        m_gain = kTurnedDownPeak / m_loudest;
        m_turnedDownDb = core::gainToDb(m_loudest / kTurnedDownPeak);
        m_position = m_range.first;
        createTarget();
        return Step::More;
    }
    if (m_durable) {
        m_out->sync();
    }
    close();
    m_done = true;
    return Step::Done;
}

bool MixWriter::measure() noexcept {
    bool fits = true;
    for (const float sample : m_block) {
        m_loudest = std::max(m_loudest, std::fabs(sample));
        fits = fits && sample <= kHighest && sample >= -1.0f;
    }
    return fits;
}

void MixWriter::createTarget() {
    m_out = std::make_unique<io::WavAppender>(m_target, m_sampleRate, io::WavAppender::Sync::OnRequest);
}

void MixWriter::close() noexcept {
    m_out.reset();
    m_mix.reset();  // the sounds too: they may be deleted or renamed
}

}  // namespace muffledduck::bridge
