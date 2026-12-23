#pragma once

namespace muffledduck::bridge {

/// The piano's tone on a device's output.
class IToneOutput {
public:
    virtual ~IToneOutput() = default;

    // ---- control thread ----
    virtual bool start() = 0;
    virtual void stop() = 0;

    // ---- any thread ----
    virtual void setGainDb(float db) noexcept = 0;
    virtual void setToneHz(float hz) noexcept = 0;
    virtual void setToneOn(bool on) noexcept = 0;
};

}  // namespace muffledduck::bridge
