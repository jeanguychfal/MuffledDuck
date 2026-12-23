// JNI glue of PcNative.kt: the system's functions, and the playback of a recording. Keep it thin.
// No C++ exception may cross JNI.

#include "JniPlatform.hpp"
#include "PcShell.hpp"

#include "muffledduck/audio/MiniaudioOutput.hpp"
#include "muffledduck/bridge/ClipRenderer.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <jni.h>

#include <cmath>
#include <exception>
#include <filesystem>
#include <memory>
#include <optional>
#include <stdexcept>
#include <string>
#include <utility>

using muffledduck::audio::MiniaudioOutput;
using muffledduck::bridge::ClipRenderer;
using muffledduck::bridge::logFailure;
namespace pc = muffledduck::pc;
namespace io = muffledduck::io;
namespace platform = muffledduck::bridge::jni;

namespace {

constexpr double kMaxClipSeconds = 3600.0;

/// What PcNative's clipState returns.
enum class ClipState : jint { Paused, Playing, Ended, DeviceLost };

/// One recording, loaded in memory, and its output. One caller at a time.
struct Clip {
    Clip(io::WavData data, double sampleRate) : renderer(std::move(data)), output(renderer, sampleRate) {}

    ClipRenderer renderer;
    MiniaudioOutput output;  ///< After the renderer, which it calls: destroyed before it.
    bool playRequested = false;

    void pause() noexcept {
        playRequested = false;
        renderer.setPlaying(false);
    }
};

Clip& clipFromHandle(jlong handle) {
    return *reinterpret_cast<Clip*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

template <typename Result, typename Work>
Result orFallback(const char* failure, Result fallback, Work&& work) noexcept {
    try {
        return work();
    } catch (const std::exception& error) {
        logFailure(platform::log(), failure, error.what());
    } catch (...) {
        logFailure(platform::log(), failure, "unknown exception");
    }
    return fallback;
}

/// Paths cross JNI as UTF-8 bytes, as in JniBridge.cpp.
std::filesystem::path pathFromUtf8(JNIEnv* env, jbyteArray utf8) {
    const jsize length = env->GetArrayLength(utf8);
    std::u8string bytes(static_cast<std::size_t>(length), u8'\0');  // a std::string would break accents on Windows
    env->GetByteArrayRegion(utf8, 0, length, reinterpret_cast<jbyte*>(bytes.data()));
    return {bytes};
}

/// Null, with a pending Java exception, if there is no memory for the array.
jbyteArray toBytes(JNIEnv* env, const void* data, std::size_t size) {
    const jsize length = static_cast<jsize>(size);
    jbyteArray array = env->NewByteArray(length);
    if (array != nullptr) {
        env->SetByteArrayRegion(array, 0, length, static_cast<const jbyte*>(data));
    }
    return array;
}

}  // namespace

extern "C" {

JNIEXPORT jbyteArray JNICALL Java_com_muffledduck_app_pc_PcNative_drainLog(JNIEnv* env, jobject) {
    return orFallback("log not read", jbyteArray{nullptr}, [env]() -> jbyteArray {
        const std::string lines = pc::drainLog();
        return lines.empty() ? nullptr : toBytes(env, lines.data(), lines.size());
    });
}

JNIEXPORT jbyteArray JNICALL Java_com_muffledduck_app_pc_PcNative_musicFolder(JNIEnv* env, jobject) {
    return orFallback("Music folder not found", jbyteArray{nullptr}, [env]() -> jbyteArray {
        const std::optional<std::u8string> folder = pc::musicFolder();
        return folder ? toBytes(env, folder->data(), folder->size()) : nullptr;
    });
}

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_pc_PcNative_showInFolder(JNIEnv* env, jobject, jbyteArray path) {
    return orFallback("file not shown in its folder", jboolean{JNI_FALSE}, [&]() -> jboolean {
        return pc::showInFolder(pathFromUtf8(env, path)) ? JNI_TRUE : JNI_FALSE;
    });
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_pc_PcNative_keepAwake(JNIEnv*, jobject, jboolean on) {
    orFallback("computer not kept awake", false, [on] {
        pc::keepAwake(on == JNI_TRUE);
        return true;
    });
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_pc_PcNative_sleptMs(JNIEnv*, jobject) {
    return static_cast<jlong>(pc::sleptMs());
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_pc_PcNative_clipOpen(JNIEnv* env, jobject, jbyteArray path) {
    return orFallback("file cannot be played", jlong{0}, [&] {
        const std::filesystem::path file = pathFromUtf8(env, path);
        // Asked before the samples are read: a very long file is not loaded.
        if (io::readWavDuration(file) > kMaxClipSeconds) {
            throw std::invalid_argument("longer than 1 hour");
        }
        io::WavData data = io::readWav(file);
        const double sampleRate = data.sampleRate;
        return reinterpret_cast<jlong>(std::make_unique<Clip>(std::move(data), sampleRate).release());
    });
}

JNIEXPORT jboolean JNICALL Java_com_muffledduck_app_pc_PcNative_clipPlay(JNIEnv*, jobject, jlong handle) {
    return orFallback("playback not started", jboolean{JNI_FALSE}, [handle]() -> jboolean {
        Clip& clip = clipFromHandle(handle);
        if (!clip.output.start()) {  // opens a lost device again
            logFailure(platform::log(), "playback not started", clip.output.lastError().c_str());
            return JNI_FALSE;
        }
        clip.playRequested = true;
        clip.renderer.setPlaying(true);
        return JNI_TRUE;
    });
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_pc_PcNative_clipPause(JNIEnv*, jobject, jlong handle) {
    clipFromHandle(handle).pause();
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_pc_PcNative_clipSeekMs(JNIEnv*, jobject, jlong handle, jlong ms) {
    Clip& clip = clipFromHandle(handle);
    if (clip.renderer.ended()) {
        clip.pause();  // moving back from the end does not start again
    }
    clip.renderer.seek(static_cast<double>(ms) / 1000.0);
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_pc_PcNative_clipPositionMs(JNIEnv*, jobject, jlong handle) {
    return static_cast<jlong>(std::llround(clipFromHandle(handle).renderer.positionSeconds() * 1000.0));
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_pc_PcNative_clipDurationMs(JNIEnv*, jobject, jlong handle) {
    // Rounded up, as the length shown in the list is.
    return static_cast<jlong>(std::ceil(clipFromHandle(handle).renderer.durationSeconds() * 1000.0));
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_pc_PcNative_clipState(JNIEnv*, jobject, jlong handle) {
    Clip& clip = clipFromHandle(handle);
    if (clip.renderer.ended()) {
        clip.pause();
        return static_cast<jint>(ClipState::Ended);
    }
    if (!clip.playRequested) {
        return static_cast<jint>(ClipState::Paused);
    }
    if (!clip.output.isRunning()) {
        clip.pause();  // if the device comes back by itself, the sound does not
        platform::log().write(muffledduck::bridge::LogLevel::Warning, "playback stopped: output lost");
        return static_cast<jint>(ClipState::DeviceLost);
    }
    return static_cast<jint>(ClipState::Playing);
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_pc_PcNative_clipClose(JNIEnv*, jobject, jlong handle) {
    delete &clipFromHandle(handle);
}

}  // extern "C"
