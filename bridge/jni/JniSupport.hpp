#pragma once

// What the JNI files of both apps share.

#include "JniPlatform.hpp"

#include <jni.h>

#include <cstddef>
#include <exception>
#include <filesystem>
#include <string>

namespace muffledduck::bridge::jni {

/// Paths cross JNI as UTF-8 bytes: GetStringUTFChars gives *modified* UTF-8, which breaks names with an emoji.
[[nodiscard]] inline std::filesystem::path pathFromUtf8(JNIEnv* env, jbyteArray utf8) {
    const jsize length = env->GetArrayLength(utf8);
    std::u8string bytes(static_cast<std::size_t>(length), u8'\0');  // a std::string would break accents on Windows
    env->GetByteArrayRegion(utf8, 0, length, reinterpret_cast<jbyte*>(bytes.data()));
    return {bytes};
}

/// No C++ exception may cross JNI: logs it as `failure`, without any path, and returns the fallback instead.
template <typename Result, typename Work>
Result orFallback(const char* failure, Result fallback, Work&& work) noexcept {
    try {
        return work();
    } catch (const std::exception& error) {
        logFailure(log(), failure, error.what());
    } catch (...) {
        logFailure(log(), failure, "unknown exception");
    }
    return fallback;
}

}  // namespace muffledduck::bridge::jni
