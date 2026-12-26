#include "muffledduck/bridge/TrackSound.hpp"

#include "FiniteSound.hpp"
#include "muffledduck/edit/LoudnessMeter.hpp"
#include "muffledduck/edit/Peaks.hpp"
#include "muffledduck/io/WavReader.hpp"

#include <memory>
#include <stdexcept>
#include <utility>

namespace muffledduck::bridge {
namespace {

/// A sound of no frames.
class NoSound final : public core::ISampleSource {
public:
    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return 0; }
    void read(std::uint64_t, std::span<float>) override {}
};

/// The shortest selection is a rule of EditSession, at this rate, whatever the sound.
[[nodiscard]] std::uint64_t minFramesAt(std::uint32_t sampleRate) {
    return edit::EditSession(std::make_unique<NoSound>(), static_cast<double>(sampleRate)).minFrames();
}

/// A sound with its edits, as it is drawn and measured, and the file's own facts.
struct Opened {
    std::uint32_t sampleRate = 0;
    std::uint64_t recordedFrames = 0;
    std::unique_ptr<core::ISampleSource> sound;
};

/// Refuses what is no sound of a track, and an edit that does not fit.
[[nodiscard]] Opened openEdited(const std::filesystem::path& file, std::span<const edit::Edit> edits) {
    std::unique_ptr<io::WavReader> reader = std::make_unique<io::WavReader>(file);
    Opened opened;
    opened.sampleRate = reader->sampleRate();
    opened.recordedFrames = reader->numFrames();
    if (opened.sampleRate < kMinSampleRate || opened.sampleRate > kMaxSampleRate) {
        throw std::invalid_argument("sample rate outside 8000 to 192000 Hz");
    }
    if (opened.recordedFrames == 0) {
        throw std::invalid_argument("no sound");
    }
    if (static_cast<double>(opened.recordedFrames) > kMaxSoundSeconds * opened.sampleRate) {
        throw std::invalid_argument("longer than 31 minutes");
    }
    opened.sound = edit::editedSound(std::make_unique<FiniteSound>(std::move(reader)),
                                     static_cast<double>(opened.sampleRate), edits);
    return opened;
}

}  // namespace

TrackShape readTrack(const std::filesystem::path& file, std::span<const edit::Edit> edits) {
    const Opened opened = openEdited(file, edits);
    TrackShape shape;
    shape.sampleRate = opened.sampleRate;
    shape.recordedFrames = opened.recordedFrames;
    shape.numFrames = opened.sound->numFrames();
    shape.minFrames = minFramesAt(shape.sampleRate);
    shape.peaks = edit::peaksOf(*opened.sound, kFramesPerPeak);
    return shape;
}

TrackLoudness readLoudness(const std::filesystem::path& file, std::span<const edit::Edit> edits) {
    const Opened opened = openEdited(file, edits);
    return {opened.sampleRate, edit::loudnessOf(*opened.sound, opened.sampleRate)};
}

}  // namespace muffledduck::bridge
