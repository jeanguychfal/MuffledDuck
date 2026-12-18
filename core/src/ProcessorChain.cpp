#include "muffledduck/core/ProcessorChain.hpp"

namespace muffledduck::core {

void ProcessorChain::prepare(const ProcessSpec& spec) {
    for (auto& processor : processors_) {
        processor->prepare(spec);
    }
}

void ProcessorChain::process(AudioBufferView buffer) noexcept {
    for (auto& processor : processors_) {
        processor->process(buffer);
    }
}

void ProcessorChain::reset() noexcept {
    for (auto& processor : processors_) {
        processor->reset();
    }
}

}  // namespace muffledduck::core
