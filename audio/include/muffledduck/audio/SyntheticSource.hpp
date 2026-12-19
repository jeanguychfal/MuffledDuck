#pragma once

#include "muffledduck/audio/ThreadedSource.hpp"
#include "muffledduck/dsp/SignalGenerator.hpp"

#include <atomic>
#include <mutex>

namespace muffledduck::audio {

/// A test signal (sine, instrument-like tone, noise, silence) at real-time pace.
/// Lets the whole engine and the UIs run without a microphone. setSpec() works while running.
class SyntheticSource final : public ThreadedSource {
public:
    explicit SyntheticSource(const dsp::SignalSpec& spec, double sampleRate = 48000.0);
    ~SyntheticSource() override { stop(); }

    void setSpec(const dsp::SignalSpec& spec);
    [[nodiscard]] dsp::SignalSpec spec() const;
    [[nodiscard]] std::string_view name() const noexcept override { return "Synthetic signal"; }

private:
    bool renderBlock(std::span<float> block) noexcept override;
    void rewind() noexcept override;

    // The generator thread is a simulated sound card, not a hard real-time thread: a mutex
    // around spec changes is acceptable here.
    mutable std::mutex m_mutex;
    dsp::SignalSpec m_spec;
    bool m_specChanged = false;
    dsp::SignalGenerator m_generator;
};

}  // namespace muffledduck::audio
