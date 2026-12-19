#include "muffledduck/core/ProcessorChain.hpp"

#include <memory>

namespace muffledduck::core {

void ProcessorChain::prepare(const ProcessSpec& spec) {
    for (std::unique_ptr<IAudioProcessor>& processor : m_processors) {
        processor->prepare(spec);
    }
}

void ProcessorChain::process(AudioBufferView buffer) noexcept {
    for (std::unique_ptr<IAudioProcessor>& processor : m_processors) {
        processor->process(buffer);
    }
}

void ProcessorChain::reset() noexcept {
    for (std::unique_ptr<IAudioProcessor>& processor : m_processors) {
        processor->reset();
    }
}

}  // namespace muffledduck::core
