#pragma once

#include "muffledduck/core/IAudioProcessor.hpp"
#include "muffledduck/core/LinearSmoother.hpp"

#include <atomic>

namespace muffledduck::plugins {

/// Volume control in decibels, smoothed to avoid clicks.
/// setGainDb() may be called from any thread (e.g. the UI).
class Gain final : public core::IAudioProcessor {
public:
    static constexpr float kMinDb = -60.0f;
    static constexpr float kMaxDb = 12.0f;
    static constexpr double kRampSeconds = 0.02;

    explicit Gain(float gainDb = 0.0f) noexcept;

    /// Clamped to [kMinDb, kMaxDb]; kMinDb means silence.
    void setGainDb(float db) noexcept;
    [[nodiscard]] float gainDb() const noexcept { return m_gainDb.load(std::memory_order_relaxed); }

    void prepare(const core::ProcessSpec& spec) override;
    void process(core::AudioBufferView buffer) noexcept override;
    void reset() noexcept override;
    [[nodiscard]] std::string_view name() const noexcept override { return "Gain"; }

private:
    [[nodiscard]] float targetGain() const noexcept;

    std::atomic<float> m_gainDb;
    core::LinearSmoother m_smoother;
};

}  // namespace muffledduck::plugins
