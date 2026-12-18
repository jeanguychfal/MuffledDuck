#pragma once

#include <cstddef>

namespace muffledduck::core {

/// What a processor needs to know before audio starts flowing.
/// Processors allocate everything in prepare(); process() must never allocate.
struct ProcessSpec {
    double sampleRate = 48000.0;
    std::size_t maxBlockSize = 512;  ///< Largest number of frames per process() call.
    std::size_t numChannels = 2;
};

}  // namespace muffledduck::core
