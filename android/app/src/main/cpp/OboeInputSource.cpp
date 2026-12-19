#include "OboeInputSource.hpp"

#include <android/log.h>

#include <span>

namespace muffledduck::android {
namespace {

constexpr const char* kTag = "MuffledDuck";

}  // namespace

OboeInputSource::~OboeInputSource() {
    stop();
}

bool OboeInputSource::start(audio::IAudioSink& sink) {
    std::lock_guard lock(m_mutex);
    closeLocked();
    m_sink = &sink;
    m_wanted = true;
    return openAndStartLocked();
}

void OboeInputSource::stop() {
    std::lock_guard lock(m_mutex);
    m_wanted = false;
    closeLocked();
}

std::string OboeInputSource::lastError() const {
    std::lock_guard lock(m_mutex);
    return m_lastError;
}

bool OboeInputSource::openAndStartLocked() {
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Input)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Shared)
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(oboe::ChannelCount::Mono)
        ->setSampleRate(kPreferredSampleRate)
        ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
        // VoiceRecognition: no automatic gain control and little processing on most phones,
        // which is what a tuner wants (VoiceCommunication would add noise suppression).
        ->setInputPreset(oboe::InputPreset::VoiceRecognition)
        ->setDataCallback(this)
        ->setErrorCallback(this);

    std::shared_ptr<oboe::AudioStream> stream;
    if (const oboe::Result result = builder.openStream(stream); result != oboe::Result::OK) {
        m_lastError = std::string("could not open the microphone: ") + oboe::convertToText(result);
        __android_log_print(ANDROID_LOG_ERROR, kTag, "%s", m_lastError.c_str());
        return false;
    }
    m_sampleRate = static_cast<double>(stream->getSampleRate());
    // Prepare the sink before the first callback can arrive (this may allocate).
    m_sink->prepare(m_sampleRate.load());

    if (const oboe::Result result = stream->requestStart(); result != oboe::Result::OK) {
        m_lastError = std::string("could not start the microphone: ") + oboe::convertToText(result);
        __android_log_print(ANDROID_LOG_ERROR, kTag, "%s", m_lastError.c_str());
        stream->close();
        return false;
    }
    __android_log_print(ANDROID_LOG_INFO, kTag, "input started: %d Hz, %s, burst %d frames, %s",
                        stream->getSampleRate(), oboe::convertToText(stream->getAudioApi()),
                        stream->getFramesPerBurst(), oboe::convertToText(stream->getSharingMode()));
    m_stream = std::move(stream);
    m_lastError.clear();
    m_running = true;
    return true;
}

void OboeInputSource::closeLocked() {
    if (m_stream) {
        m_stream->stop();
        m_stream->close();  // waits for the callback to finish
        m_stream.reset();
    }
    m_running = false;
}

oboe::DataCallbackResult OboeInputSource::onAudioReady(oboe::AudioStream* /*stream*/, void* audioData,
                                                       int32_t numFrames) {
    // Audio thread: hand the samples over and return. Nothing else.
    m_sink->onAudio(std::span<const float>(static_cast<const float*>(audioData), static_cast<std::size_t>(numFrames)));
    return oboe::DataCallbackResult::Continue;
}

void OboeInputSource::onErrorAfterClose(oboe::AudioStream* /*stream*/, oboe::Result error) {
    __android_log_print(ANDROID_LOG_WARN, kTag, "input stream closed: %s", oboe::convertToText(error));
    std::lock_guard lock(m_mutex);
    m_stream.reset();
    m_running = false;
    if (m_wanted && error == oboe::Result::ErrorDisconnected) {
        openAndStartLocked();  // e.g. a headset microphone was plugged in or out
    }
}

}  // namespace muffledduck::android
