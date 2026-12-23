// JNI glue: NativeEditEngine.kt <-> EditHost (the editor). Keep it thin: no logic here.
// Compiled into each app's JNI library, as JniBridge.cpp is.

#include "JniSupport.hpp"

#include "muffledduck/bridge/EditHost.hpp"

#include <jni.h>

#include <cstdint>
#include <memory>
#include <vector>

using muffledduck::bridge::EditHost;
using muffledduck::bridge::jni::orFallback;
using muffledduck::bridge::jni::pathFromUtf8;
namespace edit = muffledduck::edit;

namespace {

EditHost& editFromHandle(jlong handle) {
    return *reinterpret_cast<EditHost*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

/// A negative number becomes one past any sound, which EditHost refuses.
edit::FrameRange rangeOf(jlong first, jlong end) {
    return {static_cast<std::uint64_t>(first), static_cast<std::uint64_t>(end)};
}

/// Null for no peaks: refused.
jfloatArray toFloats(JNIEnv* env, const std::vector<float>& values) {
    if (values.empty()) {
        return nullptr;
    }
    const jsize length = static_cast<jsize>(values.size());
    jfloatArray array = env->NewFloatArray(length);
    if (array != nullptr) {
        env->SetFloatArrayRegion(array, 0, length, values.data());
    }
    return array;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_edit_NativeEditEngine_nativeOpen(JNIEnv* env, jclass,
                                                                                  jbyteArray path) {
    return orFallback("file cannot be edited", jlong{0}, [&] {
        return reinterpret_cast<jlong>(std::make_unique<EditHost>(pathFromUtf8(env, path)).release());
    });
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_edit_NativeEditEngine_nativeClose(JNIEnv*, jclass, jlong handle) {
    delete &editFromHandle(handle);
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_edit_NativeEditEngine_nativeSampleRate(JNIEnv*, jclass, jlong handle) {
    return static_cast<jint>(editFromHandle(handle).sampleRate());
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_edit_NativeEditEngine_nativeMinFrames(JNIEnv*, jclass, jlong handle) {
    return static_cast<jlong>(editFromHandle(handle).minFrames());
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_edit_NativeEditEngine_nativeNumFrames(JNIEnv*, jclass, jlong handle) {
    return static_cast<jlong>(editFromHandle(handle).numFrames());
}

JNIEXPORT jfloatArray JNICALL Java_com_muffledduck_app_edit_NativeEditEngine_nativePeaks(JNIEnv* env, jclass,
                                                                                         jlong handle) {
    return orFallback("waveform not read", jfloatArray{nullptr},
                      [&] { return toFloats(env, editFromHandle(handle).peaks()); });
}

JNIEXPORT jfloatArray JNICALL Java_com_muffledduck_app_edit_NativeEditEngine_nativeApply(JNIEnv* env, jclass,
                                                                                         jlong handle, jint kind,
                                                                                         jlong first, jlong end) {
    return orFallback("edit failed", jfloatArray{nullptr}, [&] {
        return toFloats(env, editFromHandle(handle).apply(static_cast<edit::EditKind>(kind), rangeOf(first, end)));
    });
}

JNIEXPORT jfloatArray JNICALL Java_com_muffledduck_app_edit_NativeEditEngine_nativeUndo(JNIEnv* env, jclass,
                                                                                        jlong handle) {
    return orFallback("undo failed", jfloatArray{nullptr},
                      [&] { return toFloats(env, editFromHandle(handle).undo()); });
}

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_edit_NativeEditEngine_nativeWrite(JNIEnv* env, jclass, jlong handle,
                                                                                      jlong first, jlong end,
                                                                                      jbyteArray path,
                                                                                      jboolean durable) {
    return orFallback("edited sound not written", jboolean{JNI_FALSE}, [&]() -> jboolean {
        editFromHandle(handle).write(rangeOf(first, end), pathFromUtf8(env, path), durable == JNI_TRUE);
        return JNI_TRUE;
    });
}

}  // extern "C"
