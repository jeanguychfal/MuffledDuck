#pragma once

#include "muffledduck/audio/IAudioSource.hpp"

#include <cstddef>
#include <memory>
#include <optional>
#include <string>
#include <vector>

namespace muffledduck::audio {

/// Desktop microphone input through miniaudio (WASAPI on Windows, ALSA/PulseAudio on Linux,
/// Core Audio on macOS). Delivers mono float samples; miniaudio converts channels and format.
class MiniaudioCaptureSource final : public IAudioSource {
public:
    struct DeviceInfo {
        std::string name;
        bool isDefault = false;
    };

    /// Capture devices in the order the index of the constructor refers to. Empty on failure.
    [[nodiscard]] static std::vector<DeviceInfo> listCaptureDevices();

    /// deviceIndex: an index into listCaptureDevices(), or nothing for the system default.
    explicit MiniaudioCaptureSource(std::optional<std::size_t> deviceIndex = std::nullopt,
                                    double preferredSampleRate = 48000.0);
    ~MiniaudioCaptureSource() override;

    MiniaudioCaptureSource(const MiniaudioCaptureSource&) = delete;
    MiniaudioCaptureSource& operator=(const MiniaudioCaptureSource&) = delete;

    bool start(IAudioSink& sink) override;
    void stop() override;
    [[nodiscard]] bool isRunning() const noexcept override;
    [[nodiscard]] double sampleRate() const noexcept override;
    [[nodiscard]] std::string_view name() const noexcept override { return "Microphone (miniaudio)"; }
    /// Name of the opened device (empty before start()).
    [[nodiscard]] std::string deviceName() const;
    [[nodiscard]] std::string lastError() const override;

private:
    struct Impl;
    std::unique_ptr<Impl> m_impl;
};

}  // namespace muffledduck::audio
