#include "muffledduck/audio/SyntheticSource.hpp"

namespace muffledduck::audio {

SyntheticSource::SyntheticSource(const dsp::SignalSpec& spec, double sampleRate)
    : ThreadedSource(sampleRate), m_spec(spec), m_generator(spec, sampleRate) {}

void SyntheticSource::setSpec(const dsp::SignalSpec& spec) {
    std::lock_guard lock(m_mutex);
    m_spec = spec;
    m_specChanged = true;
}

dsp::SignalSpec SyntheticSource::spec() const {
    std::lock_guard lock(m_mutex);
    return m_spec;
}

void SyntheticSource::rewind() noexcept {
    std::lock_guard lock(m_mutex);
    m_generator.prepare(m_spec, sampleRate());
    m_specChanged = false;
}

bool SyntheticSource::renderBlock(std::span<float> block) noexcept {
    {
        std::lock_guard lock(m_mutex);
        if (m_specChanged) {
            m_generator.prepare(m_spec, sampleRate());
            m_specChanged = false;
        }
    }
    m_generator.render(block);
    return true;
}

}  // namespace muffledduck::audio
