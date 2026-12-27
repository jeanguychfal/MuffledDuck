#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <cstdint>
#include <vector>

namespace muffledduck::edit {

/// The mean energy of each 10 ms of `sound`, weighted as the ear hears it: the K-weighting of ITU-R BS.1770
/// (ADR 0017). A block is round(0.01 * sampleRate) frames; the last one may be shorter. In dB it is
/// -0.691 + 10 log10(p). Reads the whole sound, in blocks. Not real-time. Throws what read() throws, and
/// std::invalid_argument for a sampleRate under 8000 Hz.
[[nodiscard]] std::vector<float> loudnessOf(core::ISampleSource& sound, std::uint32_t sampleRate);

}  // namespace muffledduck::edit
