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
/// The plan of a stretched sound costs this many times more than writing it (ADR 0018).
constexpr std::uint64_t kPlanWeight = 9;
/// More than ResampledSource reads past the frame it works out.
constexpr std::uint64_t kBeyond = 64;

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
        if (sound.tempo < tempo::kSlowest || sound.tempo > tempo::kFastest) {
            throw std::invalid_argument("the tempo must be 70 to 150%");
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
        if (planBefore(std::min<std::uint64_t>(m_position + m_sampleRate, m_range.end))) {
            countProgress();
            return Step::More;
        }
        const Step result = workOneSecond();
        if (result == Step::Done) {
            m_permille = 1000;
        } else {
            countProgress();
        }
        return result;
    } catch (...) {
        m_failure = std::current_exception();
        close();
        throw;
    }
}

std::unique_ptr<core::ISampleSource> MixWriter::editedFile(const Sound& sound, std::size_t index) {
    try {
        std::unique_ptr<io::WavReader> reader = std::make_unique<io::WavReader>(sound.file);
        if (reader->sampleRate() != sound.sampleRate || reader->numFrames() != sound.numFrames) {
            throw io::WavError("the file has changed");
        }
        std::unique_ptr<core::ISampleSource> source = std::make_unique<FiniteSound>(std::move(reader));
        // Under the edits: they cut and fade a sound that is in tune (ADR 0013).
        if (sound.pitch) {
            source = std::make_unique<tune::TunedSource>(std::move(source), *sound.pitch, sound.moves);
        }
        return edit::editedSound(std::move(source), sound.sampleRate, sound.edits);
    } catch (const std::bad_alloc&) {
        throw;  // not the sound's fault
    } catch (const std::exception& error) {
        throw mix::SoundReadError(index, error.what());
    }
}

std::unique_ptr<tempo::TempoSource> MixWriter::atTempo(std::unique_ptr<core::ISampleSource> source, Sound& sound) {
    try {
        if (!sound.nodes.empty()) {
            return std::make_unique<tempo::TempoSource>(std::move(source), sound.sampleRate, sound.nodes,
                                                        sound.splices);
        }
        return std::make_unique<tempo::TempoSource>(std::move(source), sound.sampleRate, sound.tempo, sound.splices);
    } catch (const std::invalid_argument&) {
        sound.splices = {};
        throw;
    }
}

const tempo::SplicePlan& MixWriter::splices(std::size_t sound) const {
    for (const Stretched& stretched : m_stretched) {
        if (stretched.sound == sound) {
            return stretched.source->splices();
        }
    }
    return m_sounds.at(sound).splices;
}

void MixWriter::open() {
    std::vector<mix::MixSource::Sound> sources;
    sources.reserve(m_sounds.size());
    std::vector<Stretched> allStretched;
    for (std::size_t index = 0; index < m_sounds.size(); ++index) {
        Sound& sound = m_sounds[index];
        std::unique_ptr<core::ISampleSource> source = editedFile(sound, index);
        tempo::TempoSource* atItsTempo = nullptr;
        // Not at 100%: the samples are then those of the sound, whatever plan comes with it.
        if (isStretched(sound)) {
            std::unique_ptr<tempo::TempoSource> stretched = atTempo(std::move(source), sound);
            atItsTempo = stretched.get();
            source = std::move(stretched);
        }
        // Never at the same rate: it filters, and the sound must stay as it is.
        if (sound.sampleRate != m_sampleRate) {
            source = std::make_unique<mix::ResampledSource>(std::move(source), sound.sampleRate, m_sampleRate);
        }
        if (atItsTempo != nullptr) {
            allStretched.push_back({index, atItsTempo, sound.start, source->numFrames(), sound.sampleRate,
                                    atItsTempo->splices().until});
        }
        sources.push_back({std::move(source), sound.start, core::dbToGain(sound.levelDb)});
    }
    m_mix = std::make_unique<mix::MixSource>(std::move(sources));
    m_stretched = std::move(allStretched);
    m_range.end = std::min(m_range.end, m_mix->numFrames());
    if (m_range.first >= m_range.end) {
        throw std::invalid_argument("nothing to write in this range");
    }
    createTarget();
}

std::uint64_t MixWriter::needed(const Stretched& stretched, std::uint64_t end) const noexcept {
    // Not heard in the range. A start can be huge: nothing is added to it before this.
    if (stretched.start >= end ||
        (stretched.start < m_range.first && m_range.first - stretched.start >= stretched.mixFrames)) {
        return 0;
    }
    const std::uint64_t heard = std::min(end - stretched.start, stretched.mixFrames);
    const std::uint64_t frames = heard * stretched.sampleRate / m_sampleRate + kBeyond;
    return std::min(frames, stretched.source->numFrames());
}

bool MixWriter::planBefore(std::uint64_t end) {
    bool planned = false;
    for (const Stretched& stretched : m_stretched) {
        // Past its end, it is not read any more.
        if (m_position >= stretched.start && m_position - stretched.start >= stretched.mixFrames) {
            continue;
        }
        const std::uint64_t frames = needed(stretched, end);
        if (stretched.source->splices().until >= frames) {
            continue;
        }
        if (planned) {
            return true;  // one piece in a step: it stays short, and can be given up
        }
        planned = true;
        try {
            if (!stretched.source->plan(frames)) {
                return true;
            }
        } catch (const std::bad_alloc&) {
            throw;
        } catch (const std::exception& error) {
            throw mix::SoundReadError(stretched.sound, error.what());
        }
    }
    return false;
}

void MixWriter::countProgress() noexcept {
    const std::uint64_t length = m_range.end - m_range.first;
    // Two passes: whether the mix fits is known late. Without the second one, it jumps to the end.
    std::uint64_t all = 2 * length;
    std::uint64_t done = m_position - m_range.first;
    if (m_pass == Pass::TurnedDown) {
        done += length;
    }
    // Only what was still to plan: with what was known, a plan at its end would be most of the way at once.
    for (const Stretched& stretched : m_stretched) {
        const std::uint64_t frames = needed(stretched, m_range.end);
        const std::uint64_t known = std::min(stretched.known, frames);
        all += kPlanWeight * (frames - known);
        done += kPlanWeight * (std::clamp(stretched.source->splices().until, known, frames) - known);
    }
    // 1000 is for Done: a mix that is turned down is written again.
    m_permille = std::max(m_permille, static_cast<int>(std::min<std::uint64_t>(done * 1000 / all, 999)));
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
    for (const Stretched& stretched : m_stretched) {
        Sound& sound = m_sounds[stretched.sound];
        try {
            sound.splices = stretched.source->splices();
        } catch (const std::bad_alloc&) {
            sound.splices = {};  // planned again when it is needed
        }
    }
    m_stretched.clear();
    m_out.reset();
    m_mix.reset();  // the sounds too: they may be deleted or renamed
}

}  // namespace muffledduck::bridge
