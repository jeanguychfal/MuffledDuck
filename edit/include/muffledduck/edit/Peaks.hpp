#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <cstddef>
#include <vector>

namespace muffledduck::edit {

/// The largest |sample| of each group of framesPerPeak frames; the last group may be shorter. framesPerPeak must not
/// be 0. Reads the whole sound, in blocks. Not real-time. Throws what read() throws.
[[nodiscard]] std::vector<float> peaksOf(core::ISampleSource& sound, std::size_t framesPerPeak);

}  // namespace muffledduck::edit
