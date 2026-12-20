// JNI glue: NativeAudioEngine.kt <-> AudioEngine (tone output, piano tool) and
// NativeTunerEngine.kt <-> TunerHost (microphone analysis). Keep it thin: no logic here.

#include "AudioEngine.hpp"
#include "TunerHost.hpp"

#include <jni.h>

#include <span>
#include <string>

using muffledduck::android::AudioEngine;
using muffledduck::android::TunerHost;

namespace {

AudioEngine* fromHandle(jlong handle) {
    return reinterpret_cast<AudioEngine*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

TunerHost* tunerFromHandle(jlong handle) {
    return reinterpret_cast<TunerHost*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

/// Lets C++ write straight into a Kotlin FloatArray. Returns false if it did not write.
template <typename Reader>
jboolean readInto(JNIEnv* env, jfloatArray array, Reader&& reader) {
    const jsize length = env->GetArrayLength(array);
    jfloat* elements = env->GetFloatArrayElements(array, nullptr);
    if (elements == nullptr) {
        return JNI_FALSE;
    }
    const bool wrote = reader(std::span<float>(elements, static_cast<std::size_t>(length)));
    env->ReleaseFloatArrayElements(array, elements, wrote ? 0 : JNI_ABORT);
    return wrote ? JNI_TRUE : JNI_FALSE;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_NativeAudioEngine_nativeCreate(JNIEnv*, jclass) {
    return reinterpret_cast<jlong>(new AudioEngine());
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_NativeAudioEngine_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    delete fromHandle(handle);
}

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_NativeAudioEngine_nativeStart(JNIEnv*, jclass, jlong handle) {
    return fromHandle(handle)->start() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_NativeAudioEngine_nativeStop(JNIEnv*, jclass, jlong handle) {
    fromHandle(handle)->stop();
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_NativeAudioEngine_nativeSetGainDb(JNIEnv*, jclass, jlong handle,
                                                                                  jfloat db) {
    fromHandle(handle)->setGainDb(db);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_NativeAudioEngine_nativeSetToneHz(JNIEnv*, jclass, jlong handle,
                                                                                  jfloat hz) {
    fromHandle(handle)->setToneHz(hz);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_NativeAudioEngine_nativeSetToneOn(JNIEnv*, jclass, jlong handle,
                                                                                  jboolean on) {
    fromHandle(handle)->setToneOn(on == JNI_TRUE);
}

// ---- Tuner (NativeTunerEngine.kt) ----

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeCreate(JNIEnv*, jclass) {
    return reinterpret_cast<jlong>(new TunerHost());
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    delete tunerFromHandle(handle);
}

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeStartMicrophone(JNIEnv*, jclass,
                                                                                                jlong handle) {
    return tunerFromHandle(handle)->startMicrophone() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeStartTestTone(JNIEnv*, jclass,
                                                                                               jlong handle, jfloat hz) {
    return tunerFromHandle(handle)->startTestTone(hz) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeSetTestTone(JNIEnv*, jclass, jlong handle,
                                                                                         jfloat hz) {
    tunerFromHandle(handle)->setTestTone(hz);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeStop(JNIEnv*, jclass, jlong handle) {
    tunerFromHandle(handle)->stop();
}

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeIsRunning(JNIEnv*, jclass,
                                                                                           jlong handle) {
    return tunerFromHandle(handle)->isRunning() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeSetInstrument(JNIEnv*, jclass,
                                                                                           jlong handle, jint id) {
    tunerFromHandle(handle)->setInstrument(id);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeSetA4(JNIEnv*, jclass, jlong handle,
                                                                                   jfloat hz) {
    tunerFromHandle(handle)->setA4Hz(hz);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeSetSmoothing(JNIEnv*, jclass,
                                                                                          jlong handle, jint frames) {
    tunerFromHandle(handle)->setSmoothingFrames(frames);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeSetReadingsPerSecond(JNIEnv*, jclass,
                                                                                                 jlong handle,
                                                                                                 jint rate) {
    tunerFromHandle(handle)->setReadingsPerSecond(rate);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeSetSpectrumEnabled(JNIEnv*, jclass,
                                                                                                jlong handle,
                                                                                                jboolean enabled) {
    tunerFromHandle(handle)->setSpectrumEnabled(enabled == JNI_TRUE);
}

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeReadTuner(JNIEnv* env, jclass,
                                                                                           jlong handle,
                                                                                           jfloatArray out) {
    return readInto(env, out, [handle](std::span<float> values) { return tunerFromHandle(handle)->readTuner(values); });
}

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeReadSpectrum(JNIEnv* env, jclass,
                                                                                              jlong handle,
                                                                                              jfloatArray out) {
    return readInto(env, out,
                    [handle](std::span<float> values) { return tunerFromHandle(handle)->readSpectrum(values); });
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeSpectrumSize(JNIEnv*, jclass) {
    return static_cast<jint>(TunerHost::kSpectrumFields);
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeTunerSize(JNIEnv*, jclass) {
    return static_cast<jint>(TunerHost::kTunerFields);
}

JNIEXPORT jdouble JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeSampleRate(JNIEnv*, jclass,
                                                                                           jlong handle) {
    return tunerFromHandle(handle)->sampleRate();
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeReceivedSamples(JNIEnv*, jclass,
                                                                                              jlong handle) {
    return static_cast<jlong>(tunerFromHandle(handle)->receivedSamples());
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeDroppedSamples(JNIEnv*, jclass,
                                                                                             jlong handle) {
    return static_cast<jlong>(tunerFromHandle(handle)->droppedSamples());
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeStartCount(JNIEnv*, jclass,
                                                                                        jlong handle) {
    return static_cast<jint>(tunerFromHandle(handle)->startCount());
}

JNIEXPORT jstring JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeLastError(JNIEnv* env, jclass,
                                                                                          jlong handle) {
    const std::string error = tunerFromHandle(handle)->lastError();
    return env->NewStringUTF(error.c_str());
}

}  // extern "C"
