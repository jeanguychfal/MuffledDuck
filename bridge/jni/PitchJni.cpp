// JNI glue: NativePitchEngine.kt <-> PitchFinder (the notes of a recording). Keep it thin: no logic here.
// Compiled into each app's JNI library, as JniBridge.cpp is.
//
// The message of a failure can hold a path, so only the class of an exception is logged.

#include "JniSupport.hpp"

#include "muffledduck/bridge/PitchFinder.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <jni.h>

#include <cstdint>
#include <memory>
#include <new>
#include <stdexcept>
#include <system_error>
#include <vector>

using muffledduck::bridge::logFailure;
using muffledduck::bridge::PitchFinder;
using muffledduck::bridge::jni::pathFromUtf8;
namespace io = muffledduck::io;
namespace tune = muffledduck::tune;
namespace platform = muffledduck::bridge::jni;

namespace {

// As in NativePitchEngine.kt.
constexpr jint kDone = 1000;
constexpr jint kFailed = -1;

PitchFinder& finderFromHandle(jlong handle) {
    return *reinterpret_cast<PitchFinder*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

jint failedSearch(const char* errorClass) noexcept {
    logFailure(platform::log(), "notes cannot be searched", errorClass);
    return kFailed;
}

/// Null: no memory, and Java has its exception.
jdoubleArray doubles(JNIEnv* env, const jdouble* values, std::size_t count) {
    const jsize length = static_cast<jsize>(count);
    jdoubleArray array = env->NewDoubleArray(length);
    if (array != nullptr) {
        env->SetDoubleArrayRegion(array, 0, length, values);
    }
    return array;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativeOpen(JNIEnv* env, jclass,
                                                                                     jbyteArray path,
                                                                                     jint sampleRate,
                                                                                     jlong recordedFrames) {
    try {
        if (sampleRate < 0 || recordedFrames < 0) {
            throw std::invalid_argument("a negative number");
        }
        std::unique_ptr<PitchFinder> finder = std::make_unique<PitchFinder>(
            pathFromUtf8(env, path), static_cast<std::uint32_t>(sampleRate),
            static_cast<std::uint64_t>(recordedFrames));
        return reinterpret_cast<jlong>(finder.release());
    } catch (const std::invalid_argument&) {
        logFailure(platform::log(), "search refused", "std::invalid_argument");
    } catch (const std::bad_alloc&) {
        logFailure(platform::log(), "search not opened", "std::bad_alloc");
    } catch (const std::system_error&) {
        logFailure(platform::log(), "search not opened", "std::system_error");
    } catch (...) {
        logFailure(platform::log(), "search not opened", "unknown exception");
    }
    return 0;
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativeStep(JNIEnv*, jclass, jlong handle) {
    try {
        PitchFinder& finder = finderFromHandle(handle);
        return finder.step() ? kDone : finder.permille();
    } catch (const std::invalid_argument&) {
        return failedSearch("std::invalid_argument");
    } catch (const io::WavError&) {
        return failedSearch("WavError");
    } catch (const std::system_error&) {
        return failedSearch("std::system_error");
    } catch (const std::bad_alloc&) {
        return failedSearch("std::bad_alloc");
    } catch (...) {
        return failedSearch("unknown exception");
    }
}

JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativeMarks(JNIEnv* env, jclass,
                                                                                              jlong handle) {
    const std::vector<double>& marks = finderFromHandle(handle).map().marks;
    return doubles(env, marks.data(), marks.size());
}

JNIEXPORT jfloatArray JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativePitches(JNIEnv* env, jclass,
                                                                                               jlong handle) {
    const std::vector<float>& pitches = finderFromHandle(handle).map().pitches;
    const jsize length = static_cast<jsize>(pitches.size());
    jfloatArray array = env->NewFloatArray(length);
    if (array != nullptr) {
        env->SetFloatArrayRegion(array, 0, length, pitches.data());
    }
    return array;
}

/// Four numbers for each note: firstMark, endMark, midi, joined (0 or 1).
JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativeNotes(JNIEnv* env, jclass,
                                                                                              jlong handle) {
    try {
        std::vector<jdouble> numbers;
        for (const tune::Note& note : finderFromHandle(handle).map().notes) {
            numbers.insert(numbers.end(), {static_cast<jdouble>(note.firstMark), static_cast<jdouble>(note.endMark),
                                           note.midi, note.joined ? 1.0 : 0.0});
        }
        return doubles(env, numbers.data(), numbers.size());
    } catch (const std::bad_alloc&) {
        logFailure(platform::log(), "notes not given", "std::bad_alloc");
    }
    return nullptr;
}

JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativeSeconds(JNIEnv* env, jclass,
                                                                                                jlong handle) {
    const tune::PitchMap& map = finderFromHandle(handle).map();
    const jdouble seconds[2] = {map.clearSeconds, map.soundSeconds};
    return doubles(env, seconds, 2);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativeClose(JNIEnv*, jclass, jlong handle) {
    delete &finderFromHandle(handle);
}

}  // extern "C"
