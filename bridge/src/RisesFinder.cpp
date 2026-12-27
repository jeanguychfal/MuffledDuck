#include "muffledduck/bridge/RisesFinder.hpp"

#include <utility>

namespace muffledduck::bridge {

RisesFinder::RisesFinder(std::filesystem::path file, std::uint32_t sampleRate, std::uint64_t recordedFrames)
    : m_steps(std::move(file), sampleRate, recordedFrames) {}

bool RisesFinder::step() {
    return m_steps.step(
        [](const beat::Rises& rises) { return rises.permille(); },  // below 1000 until the values are there
        [this](const beat::Rises& rises) { m_values = rises.values(); });
}

int RisesFinder::permille() const noexcept { return m_steps.permille(); }

}  // namespace muffledduck::bridge
