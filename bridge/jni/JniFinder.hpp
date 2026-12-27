#pragma once

// What PitchJni.cpp and BeatJni.cpp share: a finder of the bridge (PitchFinder, RisesFinder) behind a handle.
//
// The message of a failure can hold a path, so only the class of an exception is logged.

#include "JniSupport.hpp"

#include "muffledduck/io/WavFile.hpp"

#include <jni.h>

#include <cstdint>
#include <memory>
#include <new>
#include <stdexcept>
#include <system_error>

namespace muffledduck::bridge::jni {

// As in NativePitchEngine.kt and NativeBeatEngine.kt.
inline constexpr jint kDone = 1000;
inline constexpr jint kFailed = -1;

template <typename Finder>
Finder& finderFromHandle(jlong handle) {
    return *reinterpret_cast<Finder*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

/// 0: refused or not opened, and the reason is logged.
template <typename Finder>
jlong openFinder(JNIEnv* env, jbyteArray path, jint sampleRate, jlong recordedFrames, const char* refused,
                 const char* notOpened) noexcept {
    try {
        if (sampleRate < 0 || recordedFrames < 0) {
            throw std::invalid_argument("a negative number");
        }
        std::unique_ptr<Finder> finder =
            std::make_unique<Finder>(pathFromUtf8(env, path), static_cast<std::uint32_t>(sampleRate),
                                     static_cast<std::uint64_t>(recordedFrames));
        return reinterpret_cast<jlong>(finder.release());
    } catch (const std::invalid_argument&) {
        logFailure(log(), refused, "std::invalid_argument");
    } catch (const std::bad_alloc&) {
        logFailure(log(), notOpened, "std::bad_alloc");
    } catch (const std::system_error&) {
        logFailure(log(), notOpened, "std::system_error");
    } catch (...) {
        logFailure(log(), notOpened, "unknown exception");
    }
    return 0;
}

/// The permille, kDone, or kFailed with the reason logged.
template <typename Finder>
jint stepFinder(jlong handle, const char* failure) noexcept {
    const char* errorClass = "unknown exception";
    try {
        Finder& finder = finderFromHandle<Finder>(handle);
        return finder.step() ? kDone : finder.permille();
    } catch (const std::invalid_argument&) {
        errorClass = "std::invalid_argument";
    } catch (const io::WavError&) {
        errorClass = "WavError";
    } catch (const std::system_error&) {
        errorClass = "std::system_error";
    } catch (const std::bad_alloc&) {
        errorClass = "std::bad_alloc";
    } catch (...) {
    }
    logFailure(log(), failure, errorClass);
    return kFailed;
}

template <typename Finder>
void closeFinder(jlong handle) noexcept {
    delete &finderFromHandle<Finder>(handle);
}

}  // namespace muffledduck::bridge::jni
