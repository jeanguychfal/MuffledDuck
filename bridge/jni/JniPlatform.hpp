#pragma once

#include "muffledduck/audio/IAudioSource.hpp"
#include "muffledduck/bridge/ILog.hpp"
#include "muffledduck/bridge/IToneOutput.hpp"

#include <memory>

/// What JniBridge.cpp needs from the system it runs on. Implemented once per JNI library.
namespace muffledduck::bridge::jni {

[[nodiscard]] ILog& log();
[[nodiscard]] std::unique_ptr<audio::IAudioSource> makeMicrophone();
[[nodiscard]] std::unique_ptr<IToneOutput> makeToneOutput();

}  // namespace muffledduck::bridge::jni
