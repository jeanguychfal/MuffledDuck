#include "muffledduck/edit/Peaks.hpp"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <span>

namespace muffledduck::edit {
namespace {

constexpr std::size_t kBlockFrames = 65536;

}  // namespace

std::vector<float> peaksOf(core::ISampleSource& sound, std::size_t framesPerPeak) {
    const std::uint64_t numFrames = sound.numFrames();
    std::vector<float> peaks;
    peaks.reserve(static_cast<std::size_t>(numFrames / framesPerPeak + (numFrames % framesPerPeak != 0 ? 1 : 0)));

    // Whole groups only, so that no group is split between two blocks.
    std::vector<float> block(framesPerPeak * std::max<std::size_t>(1, kBlockFrames / framesPerPeak));
    for (std::uint64_t first = 0; first < numFrames; first += block.size()) {
        const std::size_t count = static_cast<std::size_t>(std::min<std::uint64_t>(block.size(), numFrames - first));
        const std::span<float> samples = std::span<float>(block).first(count);
        sound.read(first, samples);
        for (std::size_t group = 0; group < count; group += framesPerPeak) {
            float peak = 0.0f;
            for (const float sample : samples.subspan(group, std::min(framesPerPeak, count - group))) {
                peak = std::max(peak, std::fabs(sample));
            }
            peaks.push_back(peak);
        }
    }
    return peaks;
}

}  // namespace muffledduck::edit
