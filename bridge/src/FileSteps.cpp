#include "muffledduck/bridge/FileSteps.hpp"

#include "FiniteSound.hpp"
#include "muffledduck/io/WavReader.hpp"

#include <utility>

namespace muffledduck::bridge {

std::unique_ptr<core::ISampleSource> openTrackSound(const std::filesystem::path& file, std::uint32_t sampleRate,
                                                    std::uint64_t recordedFrames) {
    std::unique_ptr<io::WavReader> reader = std::make_unique<io::WavReader>(file);
    if (reader->sampleRate() != sampleRate || reader->numFrames() != recordedFrames) {
        throw io::WavError("the file has changed");
    }
    return std::make_unique<FiniteSound>(std::move(reader));
}

}  // namespace muffledduck::bridge
