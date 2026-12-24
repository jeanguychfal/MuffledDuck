#include "muffledduck/bridge/TrackSound.hpp"

#include "muffledduck/edit/Peaks.hpp"
#include "muffledduck/io/WavReader.hpp"

#include <algorithm>
#include <cmath>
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

/// A float file can hold infinities and NaN: they are silence, as in MixWriter. No peak is then one of them.
class FiniteSound final : public core::ISampleSource {
public:
    explicit FiniteSound(std::unique_ptr<core::ISampleSource> sound) : m_sound(std::move(sound)) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_sound->numFrames(); }
    void read(std::uint64_t first, std::span<float> out) override {
        m_sound->read(first, out);
        std::replace_if(out.begin(), out.end(), [](float sample) { return !std::isfinite(sample); }, 0.0f);
    }

private:
    std::unique_ptr<core::ISampleSource> m_sound;
};

/// The shortest selection is a rule of EditSession, at this rate, whatever the sound.
[[nodiscard]] std::uint64_t minFramesAt(std::uint32_t sampleRate) {
    return edit::EditSession(std::make_unique<NoSound>(), static_cast<double>(sampleRate)).minFrames();
}

}  // namespace

TrackShape readTrack(const std::filesystem::path& file, std::span<const edit::Edit> edits) {
    std::unique_ptr<io::WavReader> reader = std::make_unique<io::WavReader>(file);
    TrackShape shape;
    shape.sampleRate = reader->sampleRate();
    shape.recordedFrames = reader->numFrames();
    if (shape.sampleRate < kMinSampleRate || shape.sampleRate > kMaxSampleRate) {
        throw std::invalid_argument("sample rate outside 8000 to 192000 Hz");
    }
    if (shape.recordedFrames == 0) {
        throw std::invalid_argument("no sound");
    }
    if (static_cast<double>(shape.recordedFrames) > kMaxSoundSeconds * shape.sampleRate) {
        throw std::invalid_argument("longer than 31 minutes");
    }
    const std::unique_ptr<core::ISampleSource> sound = edit::editedSound(
        std::make_unique<FiniteSound>(std::move(reader)), static_cast<double>(shape.sampleRate), edits);
    shape.numFrames = sound->numFrames();
    shape.minFrames = minFramesAt(shape.sampleRate);
    shape.peaks = edit::peaksOf(*sound, kFramesPerPeak);
    return shape;
}

}  // namespace muffledduck::bridge
