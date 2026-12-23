#include "muffledduck/audio/MiniaudioOutput.hpp"

#include "MiniaudioConfig.hpp"

#include <miniaudio.h>

#include <cstddef>
#include <mutex>
#include <span>

namespace muffledduck::audio {
namespace {

constexpr ma_uint32 kChannels = 2;
/// The renderer works in blocks of this size, whatever the device asks for.
constexpr std::size_t kMaxFrames = 1024;

}  // namespace

struct MiniaudioOutput::Impl {
    Impl(IAudioRenderer& audioRenderer, double rate, Backend wanted)
        : renderer(audioRenderer), sampleRate(rate), backend(wanted) {}

    IAudioRenderer& renderer;
    const double sampleRate;
    const Backend backend;
    mutable std::mutex mutex;  ///< The device's life, for isRunning(). Never taken by the audio thread.
    ma_context context{};
    bool contextReady = false;
    ma_device device{};
    bool deviceReady = false;
    std::string lastError;

    static void onData(ma_device* device, void* output, const void* /*input*/, ma_uint32 frameCount) {
        // Audio thread: only render.
        Impl* self = static_cast<Impl*>(device->pUserData);
        self->renderer.render(std::span<float>(static_cast<float*>(output), std::size_t{frameCount} * kChannels));
    }

    [[nodiscard]] bool isStarted() const noexcept { return deviceReady && ma_device_is_started(&device) != 0; }

    /// False, with lastError set, if there is no output. The mutex is held.
    bool open() {
        const ma_backend nullBackend = ma_backend_null;
        const bool silent = backend == Backend::Null;
        if (ma_context_init(silent ? &nullBackend : nullptr, silent ? 1U : 0U, nullptr, &context) != MA_SUCCESS) {
            lastError = "could not initialise the audio system";
            return false;
        }
        contextReady = true;
        // Without a sound system miniaudio falls back to a device that plays nothing and reports no error.
        if (!silent && context.backend == ma_backend_null) {
            lastError = "no audio system";
            return false;
        }

        ma_device_config config = ma_device_config_init(ma_device_type_playback);
        config.playback.format = ma_format_f32;
        config.playback.channels = kChannels;
        config.sampleRate = static_cast<ma_uint32>(sampleRate);
        config.periodSizeInMilliseconds = 10;
        config.dataCallback = &Impl::onData;
        config.pUserData = this;
        if (ma_device_init(&context, &config, &device) != MA_SUCCESS) {
            lastError = "could not open the output";
            return false;
        }
        deviceReady = true;

        renderer.prepare(sampleRate, kMaxFrames);
        if (ma_device_start(&device) != MA_SUCCESS) {
            lastError = "could not start the output";
            return false;
        }
        lastError.clear();
        return true;
    }

    void close() {
        if (deviceReady) {
            ma_device_uninit(&device);  // stops the device and waits for the callback to return
            deviceReady = false;
        }
        if (contextReady) {
            ma_context_uninit(&context);
            contextReady = false;
        }
    }
};

MiniaudioOutput::MiniaudioOutput(IAudioRenderer& renderer, double sampleRate, Backend backend)
    : m_impl(std::make_unique<Impl>(renderer, sampleRate, backend)) {}

MiniaudioOutput::~MiniaudioOutput() {
    stop();
}

bool MiniaudioOutput::start() {
    std::lock_guard lock(m_impl->mutex);
    if (m_impl->isStarted()) {
        return true;
    }
    m_impl->close();  // a lost device is opened again
    const bool started = m_impl->open();
    if (!started) {
        m_impl->close();
    }
    return started;
}

void MiniaudioOutput::stop() {
    std::lock_guard lock(m_impl->mutex);
    m_impl->close();
}

bool MiniaudioOutput::isRunning() const noexcept {
    std::lock_guard lock(m_impl->mutex);
    return m_impl->isStarted();
}

std::string MiniaudioOutput::lastError() const {
    std::lock_guard lock(m_impl->mutex);
    return m_impl->lastError;
}

}  // namespace muffledduck::audio
