#include "muffledduck/dsp/PitchStabilizer.hpp"

#include <cmath>

namespace muffledduck::dsp {

void PitchStabilizer::configure(const StabilizerSettings& settings) noexcept {
    m_settings = settings;
    m_median.setLength(settings.medianLength);
    reset();
}

void PitchStabilizer::reset() noexcept {
    m_median.clear();
    m_last = {};
    m_missedFrames = 0;
}

StableReading PitchStabilizer::update(const PitchEstimate& estimate) noexcept {
    if (!estimate.voiced || estimate.frequencyHz <= 0.0f) {
        ++m_missedFrames;
        if (m_missedFrames > m_settings.holdFrames) {
            m_median.clear();
            m_last = {};
        }
        return m_last;
    }
    m_missedFrames = 0;

    if (!m_median.empty() &&
        std::fabs(centsBetween(estimate.frequencyHz, m_median.median())) > m_settings.restartJumpCents) {
        m_median.clear();
    }
    m_median.push(estimate.frequencyHz);
    const double frequency = m_median.median();
    const double exactMidi = midiFromFrequency(frequency, m_a4Hz);

    const double threshold = 0.5 + m_settings.hysteresisCents / 100.0;
    if (!m_last.hasPitch || std::fabs(exactMidi - static_cast<double>(m_last.midi)) > threshold) {
        m_last.midi = static_cast<int>(std::lround(exactMidi));
    }
    m_last.hasPitch = true;
    m_last.frequencyHz = frequency;
    m_last.cents = (exactMidi - static_cast<double>(m_last.midi)) * 100.0;
    m_last.confidence = estimate.confidence;
    return m_last;
}

}  // namespace muffledduck::dsp
