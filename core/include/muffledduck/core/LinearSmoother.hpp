#pragma once

#include <cstddef>

namespace muffledduck::core {

/// Ramps a parameter linearly to its target to avoid clicks ("zipper noise").
class LinearSmoother {
public:
    void prepare(double sampleRate, double rampSeconds) noexcept {
        const double steps = sampleRate * rampSeconds;
        m_rampSteps = steps < 1.0 ? std::size_t{1} : static_cast<std::size_t>(steps);
        setCurrentAndTarget(m_target);
    }

    void setCurrentAndTarget(float value) noexcept {
        m_current = m_target = value;
        m_stepsLeft = 0;
    }

    void setTarget(float value) noexcept {
        if (value == m_target) {
            return;
        }
        m_target = value;
        m_stepsLeft = m_rampSteps;
        m_increment = (m_target - m_current) / static_cast<float>(m_rampSteps);
    }

    [[nodiscard]] float next() noexcept {
        if (m_stepsLeft == 0) {
            return m_target;
        }
        --m_stepsLeft;
        m_current = m_stepsLeft == 0 ? m_target : m_current + m_increment;
        return m_current;
    }

    [[nodiscard]] bool isSmoothing() const noexcept { return m_stepsLeft > 0; }
    [[nodiscard]] float target() const noexcept { return m_target; }

private:
    float m_current = 0.0f;
    float m_target = 0.0f;
    float m_increment = 0.0f;
    std::size_t m_rampSteps = 1;
    std::size_t m_stepsLeft = 0;
};

}  // namespace muffledduck::core
