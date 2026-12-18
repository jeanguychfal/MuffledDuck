#pragma once

#include <cstddef>

namespace muffledduck::core {

/// Ramps a parameter linearly to its target to avoid clicks ("zipper noise").
class LinearSmoother {
public:
    void prepare(double sampleRate, double rampSeconds) noexcept {
        const double steps = sampleRate * rampSeconds;
        rampSteps_ = steps < 1.0 ? std::size_t{1} : static_cast<std::size_t>(steps);
        setCurrentAndTarget(target_);
    }

    void setCurrentAndTarget(float value) noexcept {
        current_ = target_ = value;
        stepsLeft_ = 0;
    }

    void setTarget(float value) noexcept {
        if (value == target_) {
            return;
        }
        target_ = value;
        stepsLeft_ = rampSteps_;
        increment_ = (target_ - current_) / static_cast<float>(rampSteps_);
    }

    [[nodiscard]] float next() noexcept {
        if (stepsLeft_ == 0) {
            return target_;
        }
        --stepsLeft_;
        current_ = stepsLeft_ == 0 ? target_ : current_ + increment_;
        return current_;
    }

    [[nodiscard]] bool isSmoothing() const noexcept { return stepsLeft_ > 0; }
    [[nodiscard]] float target() const noexcept { return target_; }

private:
    float current_ = 0.0f;
    float target_ = 0.0f;
    float increment_ = 0.0f;
    std::size_t rampSteps_ = 1;
    std::size_t stepsLeft_ = 0;
};

}  // namespace muffledduck::core
