// JNI glue: NativeMixEngine.kt <-> MixWriter (the mix). Keep it thin: no logic here.
// Compiled into each app's JNI library, as JniBridge.cpp is.
//
// The message of a failure can hold a path, so only the class of an exception is logged.

#include "JniSupport.hpp"

#include "muffledduck/bridge/MixWriter.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <jni.h>

#include <cstdint>
#include <memory>
#include <new>
#include <stdexcept>
#include <system_error>
#include <utility>
#include <vector>

using muffledduck::bridge::logFailure;
using muffledduck::bridge::MixWriter;
using muffledduck::bridge::jni::pathFromUtf8;
namespace io = muffledduck::io;
namespace mix = muffledduck::mix;
namespace platform = muffledduck::bridge::jni;

namespace {

// As MixStep in Kotlin; a sound that cannot be read is kSoundGone plus its index.
constexpr jint kMore = 0;
constexpr jint kDone = 1;
constexpr jint kNotWritten = 2;
constexpr jint kSoundGone = 3;

MixWriter& writerFromHandle(jlong handle) {
    return *reinterpret_cast<MixWriter*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

jint failedStep(const char* errorClass, jint code) noexcept {
    logFailure(platform::log(), "mix failed", errorClass);
    return code;
}

/// Empty: the arrays do not say the same number of sounds, or a number is negative.
std::vector<MixWriter::Sound> soundsFrom(JNIEnv* env, jobjectArray paths, jintArray sampleRates, jlongArray numFrames,
                                         jlongArray starts, jfloatArray levelsDb) {
    const jsize count = env->GetArrayLength(paths);
    if (env->GetArrayLength(sampleRates) != count || env->GetArrayLength(numFrames) != count ||
        env->GetArrayLength(starts) != count || env->GetArrayLength(levelsDb) != count) {
        return {};
    }
    std::vector<MixWriter::Sound> sounds(static_cast<std::size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        jint sampleRate = 0;
        jlong frames = 0;
        jlong start = 0;
        jfloat levelDb = 0.0f;
        env->GetIntArrayRegion(sampleRates, i, 1, &sampleRate);
        env->GetLongArrayRegion(numFrames, i, 1, &frames);
        env->GetLongArrayRegion(starts, i, 1, &start);
        env->GetFloatArrayRegion(levelsDb, i, 1, &levelDb);
        if (sampleRate < 0 || frames < 0 || start < 0) {
            return {};
        }
        const jbyteArray path = static_cast<jbyteArray>(env->GetObjectArrayElement(paths, i));
        sounds[static_cast<std::size_t>(i)] = {pathFromUtf8(env, path), static_cast<std::uint32_t>(sampleRate),
                                               static_cast<std::uint64_t>(frames), static_cast<std::uint64_t>(start),
                                               levelDb};
        env->DeleteLocalRef(path);
    }
    return sounds;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_mix_NativeMixEngine_nativeOpen(JNIEnv* env, jclass, jobjectArray paths,
                                                                                jintArray sampleRates,
                                                                                jlongArray numFrames, jlongArray starts,
                                                                                jfloatArray levelsDb, jint sampleRate,
                                                                                jbyteArray target, jboolean durable) {
    try {
        std::unique_ptr<MixWriter> writer = std::make_unique<MixWriter>(
            soundsFrom(env, paths, sampleRates, numFrames, starts, levelsDb), static_cast<std::uint32_t>(sampleRate),
            pathFromUtf8(env, target), durable == JNI_TRUE);
        return reinterpret_cast<jlong>(writer.release());
    } catch (const std::invalid_argument&) {
        logFailure(platform::log(), "mix refused", "std::invalid_argument");
    } catch (const std::bad_alloc&) {
        logFailure(platform::log(), "mix not opened", "std::bad_alloc");
    } catch (const std::system_error&) {
        logFailure(platform::log(), "mix not opened", "std::system_error");
    } catch (...) {
        logFailure(platform::log(), "mix not opened", "unknown exception");
    }
    return 0;
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_mix_NativeMixEngine_nativeStep(JNIEnv*, jclass, jlong handle) {
    try {
        return writerFromHandle(handle).step() == MixWriter::Step::Done ? kDone : kMore;
    } catch (const mix::SoundReadError& error) {
        return failedStep("SoundReadError", kSoundGone + static_cast<jint>(error.index()));
    } catch (const io::WavError&) {
        return failedStep("WavError", kNotWritten);
    } catch (const std::system_error&) {
        return failedStep("std::system_error", kNotWritten);
    } catch (const std::bad_alloc&) {
        return failedStep("std::bad_alloc", kNotWritten);
    } catch (...) {
        return failedStep("unknown exception", kNotWritten);
    }
}

JNIEXPORT jfloat JNICALL Java_com_muffledduck_app_mix_NativeMixEngine_nativeTurnedDownDb(JNIEnv*, jclass,
                                                                                         jlong handle) {
    return writerFromHandle(handle).turnedDownDb();
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_mix_NativeMixEngine_nativeClose(JNIEnv*, jclass, jlong handle) {
    delete &writerFromHandle(handle);
}

}  // extern "C"
