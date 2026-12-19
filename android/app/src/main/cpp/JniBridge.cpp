// JNI glue between NativeAudioEngine.kt and AudioEngine. Keep it thin: no logic here.

#include "AudioEngine.hpp"

#include <jni.h>

using muffledduck::android::AudioEngine;

namespace {

AudioEngine* fromHandle(jlong handle) {
    return reinterpret_cast<AudioEngine*>(handle);  // NOLINT(performance-no-int-to-ptr)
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

}  // extern "C"
