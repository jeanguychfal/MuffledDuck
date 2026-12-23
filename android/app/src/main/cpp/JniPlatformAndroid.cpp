// The phone's side of JniPlatform.hpp: logcat and Oboe.

#include "AudioEngine.hpp"
#include "JniPlatform.hpp"
#include "OboeInputSource.hpp"

#include <android/log.h>

#include <memory>
#include <string>

namespace muffledduck::bridge::jni {
namespace {

class AndroidLog final : public ILog {
public:
    void write(LogLevel level, const std::string& line) noexcept override {
        __android_log_print(priority(level), "MuffledDuck", "%s", line.c_str());
    }

private:
    static int priority(LogLevel level) noexcept {
        switch (level) {
            case LogLevel::Info: return ANDROID_LOG_INFO;
            case LogLevel::Warning: return ANDROID_LOG_WARN;
            case LogLevel::Error: return ANDROID_LOG_ERROR;
        }
        return ANDROID_LOG_ERROR;
    }
};

}  // namespace

ILog& log() {
    static AndroidLog instance;
    return instance;
}

std::unique_ptr<audio::IAudioSource> makeMicrophone() {
    return std::make_unique<android::OboeInputSource>();
}

std::unique_ptr<IToneOutput> makeToneOutput() {
    return std::make_unique<android::AudioEngine>();
}

}  // namespace muffledduck::bridge::jni
