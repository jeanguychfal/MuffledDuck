#include "muffledduck/bridge/PitchFinder.hpp"

#include <algorithm>
#include <utility>

namespace muffledduck::bridge {

PitchFinder::PitchFinder(std::filesystem::path file, std::uint32_t sampleRate, std::uint64_t recordedFrames)
    : m_steps(std::move(file), sampleRate, recordedFrames) {}

bool PitchFinder::step() {
    return m_steps.step(
        [](const tune::PitchAnalysis& analysis) {
            return std::min(999, static_cast<int>(analysis.progress() * 1000.0f));
        },
        [this](const tune::PitchAnalysis& analysis) { m_map = analysis.map(); });
}

int PitchFinder::permille() const noexcept { return m_steps.permille(); }

}  // namespace muffledduck::bridge
