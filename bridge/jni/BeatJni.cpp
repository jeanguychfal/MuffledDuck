// JNI glue: NativeBeatEngine.kt <-> RisesFinder, findBeats and match. Keep it thin: no logic here.
// Compiled into each app's JNI library, as JniBridge.cpp is.
//
// The beats cross JNI as one array of numbers, laid out as in NativeBeatEngine.kt:
//   the number of grids, then for each grid: first, period, strength, between, steady (0 or 1), lines per minute,
//   the number of beats, time and count of each, the number of lines, the time of each.
// The lines are in seconds of the sound of the rises; Kotlin turns them into frames of the recording.
//
// The message of a failure can hold a path, so only the class of an exception is logged.

#include "JniSupport.hpp"

#include "muffledduck/beat/Beats.hpp"
#include "muffledduck/beat/Match.hpp"
#include "muffledduck/bridge/RisesFinder.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <jni.h>

#include <cmath>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <new>
#include <optional>
#include <span>
#include <stdexcept>
#include <system_error>
#include <vector>

using muffledduck::bridge::logFailure;
using muffledduck::bridge::RisesFinder;
using muffledduck::bridge::jni::pathFromUtf8;
namespace beat = muffledduck::beat;
namespace io = muffledduck::io;
namespace platform = muffledduck::bridge::jni;

namespace {

// As in NativeBeatEngine.kt.
constexpr jint kDone = 1000;
constexpr jint kFailed = -1;

RisesFinder& finderFromHandle(jlong handle) {
    return *reinterpret_cast<RisesFinder*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

jint failedSearch(const char* errorClass) noexcept {
    logFailure(platform::log(), "rises cannot be made", errorClass);
    return kFailed;
}

/// Null: no memory, and Java has its exception.
jdoubleArray doubles(JNIEnv* env, const std::vector<jdouble>& values) {
    const jsize length = static_cast<jsize>(values.size());
    jdoubleArray array = env->NewDoubleArray(length);
    if (array != nullptr) {
        env->SetDoubleArrayRegion(array, 0, length, values.data());
    }
    return array;
}

std::vector<jdouble> numbersOf(const beat::Beats& beats) {
    std::vector<jdouble> numbers{static_cast<jdouble>(beats.grids.size())};
    for (const beat::Grid& grid : beats.grids) {
        numbers.insert(numbers.end(), {grid.first, grid.period, grid.strength, grid.between, grid.steady ? 1.0 : 0.0,
                                       beat::linesPerMinute(grid), static_cast<jdouble>(grid.beats.size())});
        for (const beat::Beat& each : grid.beats) {
            numbers.insert(numbers.end(), {each.time, each.count});
        }
        const std::vector<double> lines = beat::linesOf(grid);
        numbers.push_back(static_cast<jdouble>(lines.size()));
        numbers.insert(numbers.end(), lines.begin(), lines.end());
    }
    return numbers;
}

/// Reads what numbersOf() wrote, the lines left out; the times of the lines may have been replaced by frames.
/// Throws std::out_of_range: an array that ends too soon.
class Numbers {
public:
    Numbers(JNIEnv* env, jdoubleArray array) : m_values(static_cast<std::size_t>(env->GetArrayLength(array))) {
        env->GetDoubleArrayRegion(array, 0, static_cast<jsize>(m_values.size()), m_values.data());
    }

    [[nodiscard]] beat::Beats beats() {
        beat::Beats beats;
        beats.grids.resize(count());
        for (beat::Grid& grid : beats.grids) {
            grid.first = next();
            grid.period = next();
            grid.strength = static_cast<float>(next());
            grid.between = static_cast<float>(next());
            grid.steady = next() != 0.0;
            static_cast<void>(next());  // the lines per minute
            grid.beats.resize(count());
            for (beat::Beat& each : grid.beats) {
                each.time = next();
                each.count = next();
            }
            m_at += count();  // the lines
        }
        return beats;
    }

private:
    [[nodiscard]] double next() { return m_values.at(m_at++); }

    /// A number of things that follow: no more than the array holds.
    [[nodiscard]] std::size_t count() {
        const double value = next();
        if (!(value >= 0.0 && value <= static_cast<double>(m_values.size()))) {
            throw std::out_of_range("a count out of the array");
        }
        return static_cast<std::size_t>(value);
    }

    std::vector<jdouble> m_values;
    std::size_t m_at = 0;
};

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeOpen(JNIEnv* env, jclass,
                                                                                    jbyteArray path,
                                                                                    jint sampleRate,
                                                                                    jlong recordedFrames) {
    try {
        if (sampleRate < 0 || recordedFrames < 0) {
            throw std::invalid_argument("a negative number");
        }
        std::unique_ptr<RisesFinder> finder = std::make_unique<RisesFinder>(
            pathFromUtf8(env, path), static_cast<std::uint32_t>(sampleRate),
            static_cast<std::uint64_t>(recordedFrames));
        return reinterpret_cast<jlong>(finder.release());
    } catch (const std::invalid_argument&) {
        logFailure(platform::log(), "rises refused", "std::invalid_argument");
    } catch (const std::bad_alloc&) {
        logFailure(platform::log(), "rises not opened", "std::bad_alloc");
    } catch (const std::system_error&) {
        logFailure(platform::log(), "rises not opened", "std::system_error");
    } catch (...) {
        logFailure(platform::log(), "rises not opened", "unknown exception");
    }
    return 0;
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeStep(JNIEnv*, jclass, jlong handle) {
    try {
        RisesFinder& finder = finderFromHandle(handle);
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

JNIEXPORT jfloatArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeRises(JNIEnv* env, jclass,
                                                                                             jlong handle) {
    const std::vector<float>& values = finderFromHandle(handle).values();
    const jsize length = static_cast<jsize>(values.size());
    jfloatArray array = env->NewFloatArray(length);
    if (array != nullptr) {
        env->SetFloatArrayRegion(array, 0, length, values.data());
    }
    return array;
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeClose(JNIEnv*, jclass, jlong handle) {
    delete &finderFromHandle(handle);
}

JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeBeats(JNIEnv* env, jclass,
                                                                                             jfloatArray rises) {
    return platform::orFallback("beats not found", jdoubleArray{nullptr}, [env, rises] {
        std::vector<float> values(static_cast<std::size_t>(env->GetArrayLength(rises)));
        env->GetFloatArrayRegion(rises, 0, static_cast<jsize>(values.size()), values.data());
        return doubles(env, numbersOf(beat::findBeats(values)));
    });
}

/// Empty: not sure. Otherwise tempo, start, apart, the grid of the reference, that of the track, count. Null: failed.
JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeMatch(
    JNIEnv* env, jclass, jdoubleArray reference, jint referenceTempo, jdouble referenceStart, jdoubleArray track,
    jint trackTempo, jdouble trackStart) {
    return platform::orFallback("beats not matched", jdoubleArray{nullptr}, [&] {
        if (referenceTempo <= 0 || trackTempo <= 0 || !std::isfinite(referenceStart) || !std::isfinite(trackStart)) {
            throw std::invalid_argument("a tempo or a start that no track has");
        }
        const beat::Beats theirs = Numbers(env, reference).beats();
        const beat::Beats ours = Numbers(env, track).beats();
        const std::optional<beat::Matched> matched =
            beat::match({theirs, static_cast<std::uint32_t>(referenceTempo), referenceStart},
                        {ours, static_cast<std::uint32_t>(trackTempo), trackStart});
        if (!matched.has_value()) {
            return doubles(env, {});
        }
        return doubles(env, {static_cast<jdouble>(matched->tempo), matched->start, matched->apart,
                             static_cast<jdouble>(matched->referenceGrid), static_cast<jdouble>(matched->trackGrid),
                             matched->count});
    });
}

}  // extern "C"
