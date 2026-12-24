// JNI glue: NativeImportEngine.kt <-> SoundImport (the import). Keep it thin: no logic here.
// Compiled into each app's JNI library, as JniBridge.cpp is.
//
// The message of a failure can hold a path, so only the class of an exception is logged.

#include "JniSupport.hpp"

#include "muffledduck/bridge/SoundImport.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <jni.h>

#include <array>
#include <cstdint>
#include <memory>
#include <new>
#include <optional>
#include <string>
#include <system_error>
#include <type_traits>
#include <utility>

using muffledduck::bridge::logFailure;
using muffledduck::bridge::LogLevel;
using muffledduck::bridge::SoundImport;
using muffledduck::bridge::jni::pathFromUtf8;
namespace io = muffledduck::io;
namespace platform = muffledduck::bridge::jni;

namespace {

/// An import, with what its line of success says.
struct Import {
    std::uint32_t sampleRate;
    std::uint32_t numChannels;
    SoundImport sound;
};

// nativeClose() can then not fail after a sound was imported.
static_assert(std::is_nothrow_destructible_v<Import>);

Import& importFromHandle(jlong handle) {
    return *reinterpret_cast<Import*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

jint toJava(SoundImport::Step step) { return static_cast<jint>(step); }

/// What a step that threw ends with. Only a target that cannot be written is "not saved": a WavError, or on Windows the
/// std::system_error of a path that its message cannot hold. A damaged sound, a lack of memory and anything else are
/// not a matter of free space.
jint failedStep(const char* errorClass, SoundImport::Step step) noexcept {
    logFailure(platform::log(), "import failed", errorClass);
    return toJava(step);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_edit_NativeImportEngine_nativeOpen(JNIEnv* env, jclass,
                                                                                    jbyteArray source,
                                                                                    jbyteArray target) {
    try {
        std::unique_ptr<io::ISoundStream> sound = io::openSoundFile(pathFromUtf8(env, source));
        if (!sound) {
            logFailure(platform::log(), "import refused", "not a readable WAV, MP3 or FLAC sound");
            return 0;
        }
        const std::uint32_t sampleRate = sound->sampleRate();
        const std::uint32_t numChannels = sound->numChannels();
        std::unique_ptr<Import> opened(
            new Import{sampleRate, numChannels, SoundImport(std::move(sound), pathFromUtf8(env, target))});
        return reinterpret_cast<jlong>(opened.release());
    } catch (const std::bad_alloc&) {
        logFailure(platform::log(), "import not opened", "std::bad_alloc");
    } catch (const std::system_error&) {
        logFailure(platform::log(), "import not opened", "std::system_error");
    } catch (...) {
        logFailure(platform::log(), "import not opened", "unknown exception");
    }
    return 0;
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_edit_NativeImportEngine_nativeClose(JNIEnv*, jclass, jlong handle) {
    delete &importFromHandle(handle);
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_edit_NativeImportEngine_nativeStep(JNIEnv*, jclass, jlong handle) {
    try {
        Import& import = importFromHandle(handle);
        const SoundImport::Step step = import.sound.step();
        if (step == SoundImport::Step::Done) {
            platform::log().write(LogLevel::Info, "import: decoded, " + std::to_string(import.sampleRate) + " Hz, " +
                                                      std::to_string(import.numChannels) + " channel(s)");
        }
        return toJava(step);
    } catch (const io::SoundError&) {
        return failedStep("SoundError", SoundImport::Step::NotASound);
    } catch (const io::WavError&) {
        return failedStep("WavError", SoundImport::Step::NotSaved);
    } catch (const std::system_error&) {
        return failedStep("std::system_error", SoundImport::Step::NotSaved);
    } catch (const std::bad_alloc&) {
        return failedStep("std::bad_alloc", SoundImport::Step::NotASound);
    } catch (...) {
        return failedStep("unknown exception", SoundImport::Step::NotASound);
    }
}

/// Negative: the length is not known.
JNIEXPORT jfloat JNICALL Java_com_muffledduck_app_edit_NativeImportEngine_nativeProgress(JNIEnv*, jclass,
                                                                                         jlong handle) {
    return static_cast<jfloat>(importFromHandle(handle).sound.progress().value_or(-1.0));
}

/// {frames read, frames stated, sample rate}, or null: nothing is missing.
JNIEXPORT jlongArray JNICALL Java_com_muffledduck_app_edit_NativeImportEngine_nativePartlyRead(JNIEnv* env, jclass,
                                                                                               jlong handle) {
    const std::optional<SoundImport::PartlyRead> partly = importFromHandle(handle).sound.partlyRead();
    if (!partly) {
        return nullptr;
    }
    const std::array<jlong, 3> values{static_cast<jlong>(partly->framesRead), static_cast<jlong>(partly->framesStated),
                                      static_cast<jlong>(partly->sampleRate)};
    jlongArray array = env->NewLongArray(static_cast<jsize>(values.size()));
    if (array != nullptr) {
        env->SetLongArrayRegion(array, 0, static_cast<jsize>(values.size()), values.data());
    }
    return array;
}

}  // extern "C"
