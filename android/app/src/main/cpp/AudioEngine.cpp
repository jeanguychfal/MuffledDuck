#include "AudioEngine.hpp"

#include <android/log.h>

#include <algorithm>
#include <span>

namespace muffledduck::android {
namespace {

constexpr const char* kTag = "MuffledDuck";
constexpr std::size_t kChannels = 2;

}  // namespace

AudioEngine::AudioEngine() = default;

AudioEngine::~AudioEngine() {
    stop();
}

bool AudioEngine::start() {
    std::lock_guard lock(m_mutex);
    m_wantsToPlay = true;
    return m_stream != nullptr || openAndStartLocked();
}

void AudioEngine::stop() {
    std::lock_guard lock(m_mutex);
    m_wantsToPlay = false;
    closeLocked();
}

bool AudioEngine::openAndStartLocked() {
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(static_cast<int>(kChannels))
        ->setDataCallback(this)
        ->setErrorCallback(this);

    std::shared_ptr<oboe::AudioStream> stream;
    if (const oboe::Result result = builder.openStream(stream); result != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "openStream failed: %s", oboe::convertToText(result));
        return false;
    }

    // Allocate everything before the audio thread starts.
    const std::size_t maxBlock = static_cast<std::size_t>(std::max(stream->getFramesPerBurst(), 256));
    m_renderer.prepare(static_cast<double>(stream->getSampleRate()), maxBlock);

    if (const oboe::Result result = stream->requestStart(); result != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "requestStart failed: %s", oboe::convertToText(result));
        stream->close();
        return false;
    }
    __android_log_print(ANDROID_LOG_INFO, kTag, "stream started: %d Hz, burst %d frames",
                        stream->getSampleRate(), stream->getFramesPerBurst());
    m_stream = std::move(stream);
    return true;
}

void AudioEngine::closeLocked() {
    if (m_stream) {
        m_stream->stop();
        m_stream->close();
        m_stream.reset();
    }
}

oboe::DataCallbackResult AudioEngine::onAudioReady(oboe::AudioStream* /*stream*/, void* audioData,
                                                   int32_t numFrames) {
    m_renderer.render(std::span<float>(static_cast<float*>(audioData),
                                       static_cast<std::size_t>(numFrames) * kChannels));
    return oboe::DataCallbackResult::Continue;
}

void AudioEngine::onErrorAfterClose(oboe::AudioStream* /*stream*/, oboe::Result error) {
    // Typically headphones were plugged/unplugged: reopen on the new device.
    __android_log_print(ANDROID_LOG_WARN, kTag, "stream closed: %s", oboe::convertToText(error));
    std::lock_guard lock(m_mutex);
    m_stream.reset();
    if (m_wantsToPlay && error == oboe::Result::ErrorDisconnected) {
        openAndStartLocked();
    }
}

}  // namespace muffledduck::android
