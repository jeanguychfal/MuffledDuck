#include "muffledduck/audio/MiniaudioCaptureSource.hpp"

#include "MiniaudioConfig.hpp"

#include <miniaudio.h>

#include <span>

namespace muffledduck::audio {

struct MiniaudioCaptureSource::Impl {
    std::optional<std::size_t> deviceIndex;
    double preferredSampleRate = 48000.0;
    ma_context context{};
    bool contextReady = false;
    ma_device device{};
    bool deviceReady = false;
    IAudioSink* sink = nullptr;
    double sampleRate = 0.0;
    std::string deviceName;
    std::string lastError;

    static void onData(ma_device* device, void* /*output*/, const void* input, ma_uint32 frameCount) {
        // Audio thread: only forward the samples.
        Impl* self = static_cast<Impl*>(device->pUserData);
        if (self->sink != nullptr && input != nullptr) {
            self->sink->onAudio(std::span<const float>(static_cast<const float*>(input), frameCount));
        }
    }

    /// miniaudio has moved to the new default microphone: the sink is prepared again, as with Oboe's class. In its
    /// Windows code the stream is stopped meanwhile, so no onAudio() runs.
    static void onNotification(const ma_device_notification* notification) {
        Impl* self = static_cast<Impl*>(notification->pDevice->pUserData);
        if (notification->type == ma_device_notification_type_rerouted && self->sink != nullptr) {
            self->sink->prepare(self->sampleRate);
        }
    }

    void close() {
        if (deviceReady) {
            ma_device_uninit(&device);
            deviceReady = false;
        }
        if (contextReady) {
            ma_context_uninit(&context);
            contextReady = false;
        }
        sink = nullptr;
    }
};

std::vector<MiniaudioCaptureSource::DeviceInfo> MiniaudioCaptureSource::listCaptureDevices() {
    std::vector<DeviceInfo> result;
    ma_context context;
    if (ma_context_init(nullptr, 0, nullptr, &context) != MA_SUCCESS) {
        return result;
    }
    if (context.backend == ma_backend_null) {
        ma_context_uninit(&context);
        return result;
    }
    ma_device_info* captureInfos = nullptr;
    ma_uint32 captureCount = 0;
    if (ma_context_get_devices(&context, nullptr, nullptr, &captureInfos, &captureCount) == MA_SUCCESS) {
        for (ma_uint32 i = 0; i < captureCount; ++i) {
            result.push_back({captureInfos[i].name, captureInfos[i].isDefault != 0});
        }
    }
    ma_context_uninit(&context);
    return result;
}

MiniaudioCaptureSource::MiniaudioCaptureSource(std::optional<std::size_t> deviceIndex, double preferredSampleRate)
    : m_impl(std::make_unique<Impl>()) {
    m_impl->deviceIndex = deviceIndex;
    m_impl->preferredSampleRate = preferredSampleRate;
}

MiniaudioCaptureSource::~MiniaudioCaptureSource() {
    stop();
}

bool MiniaudioCaptureSource::start(IAudioSink& sink) {
    stop();
    Impl& impl = *m_impl;
    if (ma_context_init(nullptr, 0, nullptr, &impl.context) != MA_SUCCESS) {
        impl.lastError = "could not initialise the audio system";
        return false;
    }
    impl.contextReady = true;
    // Without a sound system miniaudio falls back to a "null" device, which looks like a silent microphone that works.
    if (impl.context.backend == ma_backend_null) {
        impl.lastError = "no audio system";
        impl.close();
        return false;
    }

    ma_device_config config = ma_device_config_init(ma_device_type_capture);
    config.capture.format = ma_format_f32;
    config.capture.channels = 1;
    config.sampleRate = static_cast<ma_uint32>(impl.preferredSampleRate);
    config.periodSizeInMilliseconds = 10;
    config.dataCallback = &Impl::onData;
    config.notificationCallback = &Impl::onNotification;
    config.pUserData = &impl;

    ma_device_info* captureInfos = nullptr;
    ma_uint32 captureCount = 0;
    if (impl.deviceIndex) {
        if (ma_context_get_devices(&impl.context, nullptr, nullptr, &captureInfos, &captureCount) != MA_SUCCESS ||
            *impl.deviceIndex >= captureCount) {
            impl.lastError = "no capture device with that number (see --list-devices)";
            impl.close();
            return false;
        }
        config.capture.pDeviceID = &captureInfos[*impl.deviceIndex].id;
    }

    if (ma_device_init(&impl.context, &config, &impl.device) != MA_SUCCESS) {
        impl.lastError = "could not open the microphone";
        impl.close();
        return false;
    }
    impl.deviceReady = true;
    impl.sampleRate = static_cast<double>(impl.device.sampleRate);
    impl.deviceName = impl.device.capture.name;

    sink.prepare(impl.sampleRate);
    impl.sink = &sink;
    if (ma_device_start(&impl.device) != MA_SUCCESS) {
        impl.lastError = "could not start the microphone";
        impl.close();
        return false;
    }
    impl.lastError.clear();
    return true;
}

void MiniaudioCaptureSource::stop() {
    if (m_impl) {
        m_impl->close();  // ma_device_uninit stops the device and waits for the callback to return
    }
}

bool MiniaudioCaptureSource::isRunning() const noexcept {
    return m_impl->deviceReady && ma_device_is_started(&m_impl->device) != 0;
}

double MiniaudioCaptureSource::sampleRate() const noexcept {
    return m_impl->sampleRate;
}

std::string MiniaudioCaptureSource::deviceName() const {
    return m_impl->deviceName;
}

std::string MiniaudioCaptureSource::lastError() const {
    return m_impl->lastError;
}

}  // namespace muffledduck::audio
