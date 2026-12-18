#include "AudioEngine.hpp"

#include <android/log.h>

#include <algorithm>

namespace muffledduck::android {
namespace {

constexpr const char* kTag = "MuffledDuck";
constexpr std::size_t kChannels = 2;

}  // namespace

AudioEngine::AudioEngine() {
    tone_ = &chain_.add(std::make_unique<core::SineGenerator>(440.0f, 0.25f));
    gain_ = &chain_.add(std::make_unique<plugins::Gain>(-12.0f));
}

AudioEngine::~AudioEngine() {
    stop();
}

bool AudioEngine::start() {
    std::lock_guard lock(mutex_);
    wantsToPlay_ = true;
    return stream_ != nullptr || openAndStartLocked();
}

void AudioEngine::stop() {
    std::lock_guard lock(mutex_);
    wantsToPlay_ = false;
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
    if (const auto result = builder.openStream(stream); result != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "openStream failed: %s", oboe::convertToText(result));
        return false;
    }

    // Allocate everything before the audio thread starts.
    const auto maxBlock = static_cast<std::size_t>(std::max(stream->getFramesPerBurst(), 256));
    scratch_.resize(kChannels, maxBlock);
    chain_.prepare({static_cast<double>(stream->getSampleRate()), maxBlock, kChannels});

    if (const auto result = stream->requestStart(); result != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "requestStart failed: %s", oboe::convertToText(result));
        stream->close();
        return false;
    }
    __android_log_print(ANDROID_LOG_INFO, kTag, "stream started: %d Hz, burst %d frames",
                        stream->getSampleRate(), stream->getFramesPerBurst());
    stream_ = std::move(stream);
    return true;
}

void AudioEngine::closeLocked() {
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
}

oboe::DataCallbackResult AudioEngine::onAudioReady(oboe::AudioStream* /*stream*/, void* audioData,
                                                   int32_t numFrames) {
    auto* out = static_cast<float*>(audioData);
    auto remaining = static_cast<std::size_t>(numFrames);

    // Oboe may ask for more frames than our block size: process in chunks.
    while (remaining > 0) {
        const std::size_t frames = std::min(remaining, scratch_.numFrames());
        auto block = scratch_.view(frames);
        chain_.process(block);

        // The chain works on planar buffers; Oboe wants interleaved samples.
        for (std::size_t frame = 0; frame < frames; ++frame) {
            for (std::size_t ch = 0; ch < kChannels; ++ch) {
                *out++ = block.channel(ch)[frame];
            }
        }
        remaining -= frames;
    }
    return oboe::DataCallbackResult::Continue;
}

void AudioEngine::onErrorAfterClose(oboe::AudioStream* /*stream*/, oboe::Result error) {
    // Typically headphones were plugged/unplugged: reopen on the new device.
    __android_log_print(ANDROID_LOG_WARN, kTag, "stream closed: %s", oboe::convertToText(error));
    std::lock_guard lock(mutex_);
    stream_.reset();
    if (wantsToPlay_ && error == oboe::Result::ErrorDisconnected) {
        openAndStartLocked();
    }
}

}  // namespace muffledduck::android
