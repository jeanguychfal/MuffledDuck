#pragma once

#include "muffledduck/audio/IAudioRenderer.hpp"

#include <memory>
#include <string>

namespace muffledduck::audio {

/// Default output through miniaudio, which follows a change of default device by itself. Control thread.
class MiniaudioOutput {
public:
    enum class Backend { System, Null };  ///< Null: no sound, for tests.

    /// renderer must outlive it, and is called at this rate, whatever the device's.
    explicit MiniaudioOutput(IAudioRenderer& renderer, double sampleRate = 48000.0, Backend backend = Backend::System);
    ~MiniaudioOutput();

    MiniaudioOutput(const MiniaudioOutput&) = delete;
    MiniaudioOutput& operator=(const MiniaudioOutput&) = delete;

    bool start();  ///< False if there is no output: see lastError(). Repeating it is safe.
    void stop();   ///< After it, render() is no longer called.
    [[nodiscard]] bool isRunning() const noexcept;  ///< Any thread. False once the device is lost.
    [[nodiscard]] std::string lastError() const;

private:
    struct Impl;
    std::unique_ptr<Impl> m_impl;
};

}  // namespace muffledduck::audio
