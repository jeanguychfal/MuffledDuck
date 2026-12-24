#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <span>
#include <utility>

namespace muffledduck::bridge {

/// A float file can hold infinities and NaN: they are silence. Around the file, before its edits and its conversion,
/// which would spread them; what is drawn of a track (readTrack) and what is mixed (MixWriter) both read it so.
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

}  // namespace muffledduck::bridge
