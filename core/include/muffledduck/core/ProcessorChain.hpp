#pragma once

#include "muffledduck/core/IAudioProcessor.hpp"

#include <cstddef>
#include <memory>
#include <vector>

namespace muffledduck::core {

/// Runs processors in series. A chain is itself a processor (composite), so
/// chains can be nested and hosts only ever deal with IAudioProcessor.
class ProcessorChain final : public IAudioProcessor {
public:
    /// Adds a processor at the end. Call before prepare(), not from the audio thread.
    /// Returns a reference to the added processor so the caller can keep a handle.
    template <typename Processor>
    Processor& add(std::unique_ptr<Processor> processor) {
        Processor& ref = *processor;
        m_processors.push_back(std::move(processor));
        return ref;
    }

    [[nodiscard]] std::size_t size() const noexcept { return m_processors.size(); }

    void prepare(const ProcessSpec& spec) override;
    void process(AudioBufferView buffer) noexcept override;
    void reset() noexcept override;
    [[nodiscard]] std::string_view name() const noexcept override { return "ProcessorChain"; }

private:
    std::vector<std::unique_ptr<IAudioProcessor>> m_processors;
};

}  // namespace muffledduck::core
