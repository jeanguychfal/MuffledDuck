// JNI glue: NativeAudioEngine.kt <-> AudioEngine (tone output, piano tool) and
// NativeTunerEngine.kt <-> TunerHost (microphone analysis). Keep it thin: no logic here.

#include "AudioEngine.hpp"
#include "TunerHost.hpp"

#include <android/log.h>
#include <jni.h>

#include <cctype>
#include <cstring>
#include <exception>
#include <filesystem>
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

/// Paths cross JNI as UTF-8 bytes: GetStringUTFChars gives *modified* UTF-8, which breaks names with an emoji.
std::filesystem::path pathFromUtf8(JNIEnv* env, jbyteArray utf8) {
    const jsize length = env->GetArrayLength(utf8);
    std::string bytes(static_cast<std::size_t>(length), '\0');
    env->GetByteArrayRegion(utf8, 0, length, reinterpret_cast<jbyte*>(bytes.data()));
    return {bytes};
}

/// How much of an exception's message can be logged: up to its first absolute path, which could hold a name
/// that the user typed. Allocates nothing: the error may be a lack of memory.
int lengthBeforePath(const char* message) noexcept {
    std::size_t i = 0;
    while (message[i] != '\0' &&
           !(message[i] == '/' && (i == 0 || std::isalnum(static_cast<unsigned char>(message[i - 1])) == 0))) {
        ++i;
    }
    return static_cast<int>(i);
}

/// No C++ exception may cross JNI: logs it under the name of the call, and returns the fallback instead.
template <typename Result, typename Work>
Result orFallback(const char* call, Result fallback, Work&& work) noexcept {
    try {
        return work();
    } catch (const std::exception& error) {
        const int length = lengthBeforePath(error.what());
        __android_log_print(ANDROID_LOG_ERROR, "MuffledDuck", "%s failed: %.*s%s", call, length, error.what(),
                            static_cast<std::size_t>(length) < std::strlen(error.what()) ? "<file>" : "");
    } catch (...) {
        __android_log_print(ANDROID_LOG_ERROR, "MuffledDuck", "%s failed: unknown exception", call);
    }
    return fallback;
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
    // The take recorder allocates its buffers here. 0: Kotlin then does nothing.
    return orFallback("create of the tuner", jlong{0}, [] { return reinterpret_cast<jlong>(new TunerHost()); });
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

// ---- Takes (NativeTunerEngine.kt as RecorderEngine) ----

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeStartTake(JNIEnv* env, jclass,
                                                                                           jlong handle,
                                                                                           jbyteArray path,
                                                                                           jdouble maxSeconds) {
    return orFallback("start of a take", jboolean{JNI_FALSE}, [&]() -> jboolean {
        return tunerFromHandle(handle)->startTake(pathFromUtf8(env, path), maxSeconds) ? JNI_TRUE : JNI_FALSE;
    });
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeFinishTake(JNIEnv*, jclass, jlong handle) {
    return orFallback("end of a take", static_cast<jint>(TunerHost::TakeOutcome::NoSound),
                      [handle] { return static_cast<jint>(tunerFromHandle(handle)->finishTake()); });
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeTakeElapsedMs(JNIEnv*, jclass,
                                                                                            jlong handle) {
    return static_cast<jlong>(tunerFromHandle(handle)->takeElapsedMs());
}

JNIEXPORT jfloat JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeTakePeak(JNIEnv*, jclass, jlong handle) {
    return tunerFromHandle(handle)->takePeak();
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_audio_NativeTunerEngine_nativeWavDurationMs(JNIEnv* env, jclass,
                                                                                            jbyteArray path) {
    return orFallback("length of a file", jlong{-1},
                      [&] { return static_cast<jlong>(TunerHost::wavDurationMs(pathFromUtf8(env, path))); });
}

}  // extern "C"
