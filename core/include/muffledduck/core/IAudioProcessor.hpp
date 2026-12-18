#pragma once

#include "muffledduck/core/AudioBufferView.hpp"
#include "muffledduck/core/ProcessSpec.hpp"

#include <string_view>

namespace muffledduck::core {

/// The one abstraction every plugin implements.
///
/// Lifecycle: prepare() once (or again when the spec changes), then any number of
/// process() calls from the audio thread. reset() clears internal state (tails,
/// filters) without reallocating.
///
/// Real-time rules for process(): no allocation, no locks, no I/O, no exceptions.
class IAudioProcessor {
public:
    virtual ~IAudioProcessor() = default;

    virtual void prepare(const ProcessSpec& spec) = 0;
    /// Processes audio in place. buffer.numFrames() <= spec.maxBlockSize.
    virtual void process(AudioBufferView buffer) noexcept = 0;
    virtual void reset() noexcept = 0;

    [[nodiscard]] virtual std::string_view name() const noexcept = 0;

protected:
    IAudioProcessor() = default;
    IAudioProcessor(const IAudioProcessor&) = default;
    IAudioProcessor& operator=(const IAudioProcessor&) = default;
    IAudioProcessor(IAudioProcessor&&) = default;
    IAudioProcessor& operator=(IAudioProcessor&&) = default;
};

}  // namespace muffledduck::core
