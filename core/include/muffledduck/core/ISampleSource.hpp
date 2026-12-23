#pragma once

#include <cstdint>
#include <span>

namespace muffledduck::core {

/// A stored mono sound that can be read anywhere, in any order. Not real-time: read() may block and throw. One thread
/// at a time.
class ISampleSource {
public:
    virtual ~ISampleSource() = default;

    [[nodiscard]] virtual std::uint64_t numFrames() const noexcept = 0;

    /// Fills `out` with the frames from `first` on. first + out.size() must be <= numFrames().
    virtual void read(std::uint64_t first, std::span<float> out) = 0;
};

}  // namespace muffledduck::core
