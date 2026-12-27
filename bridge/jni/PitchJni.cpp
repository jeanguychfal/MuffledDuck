// JNI glue: NativePitchEngine.kt <-> PitchFinder (the notes of a recording). Keep it thin: no logic here.
// Compiled into each app's JNI library, as JniBridge.cpp is.

#include "JniFinder.hpp"
#include "JniSupport.hpp"

#include "muffledduck/bridge/PitchFinder.hpp"

#include <jni.h>

#include <cstdint>
#include <new>
#include <vector>

using muffledduck::bridge::logFailure;
using muffledduck::bridge::PitchFinder;
namespace tune = muffledduck::tune;
namespace platform = muffledduck::bridge::jni;

namespace {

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
                                                                                     jbyteArray path, jint sampleRate,
                                                                                     jlong recordedFrames) {
    return platform::openFinder<PitchFinder>(env, path, sampleRate, recordedFrames, "search refused",
                                             "search not opened");
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativeStep(JNIEnv*, jclass, jlong handle) {
    return platform::stepFinder<PitchFinder>(handle, "notes cannot be searched");
}

JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativeMarks(JNIEnv* env, jclass,
                                                                                             jlong handle) {
    const std::vector<double>& marks = platform::finderFromHandle<PitchFinder>(handle).map().marks;
    return doubles(env, marks.data(), marks.size());
}

JNIEXPORT jfloatArray JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativePitches(JNIEnv* env, jclass,
                                                                                              jlong handle) {
    const std::vector<float>& pitches = platform::finderFromHandle<PitchFinder>(handle).map().pitches;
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
        for (const tune::Note& note : platform::finderFromHandle<PitchFinder>(handle).map().notes) {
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
    const tune::PitchMap& map = platform::finderFromHandle<PitchFinder>(handle).map();
    const jdouble seconds[2] = {map.clearSeconds, map.soundSeconds};
    return doubles(env, seconds, 2);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_tracks_NativePitchEngine_nativeClose(JNIEnv*, jclass, jlong handle) {
    platform::closeFinder<PitchFinder>(handle);
}

}  // extern "C"
