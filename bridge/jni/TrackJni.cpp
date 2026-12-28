// JNI glue: NativeTrackEngine.kt <-> readTrack, readLoudness, MixWriter and SplicePlanner (the tracks). Keep it thin: no logic here.
// Compiled into each app's JNI library, as JniBridge.cpp is.
//
// The message of a failure can hold a path, so only the class of an exception is logged.

#include "JniSupport.hpp"

#include "muffledduck/bridge/MixWriter.hpp"
#include "muffledduck/bridge/SplicePlanner.hpp"
#include "muffledduck/bridge/TrackSound.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <jni.h>

#include <cmath>
#include <cstdint>
#include <limits>
#include <memory>
#include <new>
#include <optional>
#include <stdexcept>
#include <system_error>
#include <utility>
#include <vector>

using muffledduck::bridge::logFailure;
using muffledduck::bridge::MixWriter;
using muffledduck::bridge::readLoudness;
using muffledduck::bridge::readTrack;
using muffledduck::bridge::SplicePlanner;
using muffledduck::bridge::TrackLoudness;
using muffledduck::bridge::TrackShape;
using muffledduck::bridge::jni::pathFromUtf8;
namespace edit = muffledduck::edit;
namespace io = muffledduck::io;
namespace mix = muffledduck::mix;
namespace tune = muffledduck::tune;
namespace platform = muffledduck::bridge::jni;
namespace tempo = muffledduck::tempo;

namespace {

// As MixStep in Kotlin; a sound that cannot be read is kSoundGone plus its index.
constexpr jint kMore = 0;
constexpr jint kDone = 1;
constexpr jint kNotWritten = 2;
constexpr jint kSoundGone = 3;

// As NativeTrackEngine.kt, for a step of a planning.
constexpr jint kPlanMore = 0;
constexpr jint kPlanComplete = 1;
constexpr jint kPlanFailed = -1;

/// More than a sound of 31 minutes can have: splices are 4 ms apart or more.
constexpr jsize kMostSplices = 1'000'000;
/// A node for each mark of a track, of which there are at most 1000, and its two ends; with room to spare.
constexpr jsize kMostNodes = 100'000;
/// Every whole number up to here is a double of its own.
constexpr double kLargestFrame = 9007199254740992.0;

MixWriter& writerFromHandle(jlong handle) {
    return *reinterpret_cast<MixWriter*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

SplicePlanner& plannerFromHandle(jlong handle) {
    return *reinterpret_cast<SplicePlanner*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

jint failedStep(const char* errorClass, jint code) noexcept {
    logFailure(platform::log(), "mix failed", errorClass);
    return code;
}

/// The `count` / 3 gains of a Volume, from `at` on: first, end, hundredths of dB. The library checks them: a negative
/// frame becomes one that is past the end of any sound, and no hundredths out of range come back into it as a float.
std::vector<edit::Gain> gainsFrom(JNIEnv* env, jlongArray numbers, jsize at, jsize count) {
    std::vector<edit::Gain> gains(static_cast<std::size_t>(count / 3));
    for (edit::Gain& gain : gains) {
        jlong values[3] = {};
        env->GetLongArrayRegion(numbers, at, 3, values);
        at += 3;
        gain = {{static_cast<std::uint64_t>(values[0]), static_cast<std::uint64_t>(values[1])},
                static_cast<float>(values[2]) / 100.0f};
    }
    return gains;
}

/// For each edit: kind, first, end, count, then `count` numbers. 2 for Repeat (copies, every), 3 for each gain of a
/// Volume, 0 for the others. Nothing: numbers missing or left over, a negative one (those of a gain are left to the
/// library), an unknown kind or a count that is not that of the kind.
std::optional<std::vector<edit::Edit>> editsFrom(JNIEnv* env, jlongArray numbers) {
    const jsize count = env->GetArrayLength(numbers);
    std::vector<edit::Edit> edits;
    jsize at = 0;
    while (at < count) {
        jlong head[4] = {};
        if (count - at < 4) {
            return std::nullopt;
        }
        env->GetLongArrayRegion(numbers, at, 4, head);
        at += 4;
        if (head[0] < 0 || head[0] > static_cast<jlong>(edit::EditKind::Volume) || head[1] < 0 || head[2] < 0 ||
            head[3] < 0 || head[3] > count - at) {
            return std::nullopt;
        }
        edit::Edit next{static_cast<edit::EditKind>(head[0]),
                        {static_cast<std::uint64_t>(head[1]), static_cast<std::uint64_t>(head[2])}};
        const jsize own = static_cast<jsize>(head[3]);  // Not over what is left, so it fits.
        if (next.kind == edit::EditKind::Volume) {
            if (own % 3 != 0) {
                return std::nullopt;
            }
            next.gains = gainsFrom(env, numbers, at, own);
        } else if (next.kind == edit::EditKind::Repeat) {
            jlong values[2] = {};
            if (own != 2) {
                return std::nullopt;
            }
            env->GetLongArrayRegion(numbers, at, 2, values);
            if (values[0] < 0 || values[0] > std::numeric_limits<std::uint32_t>::max() || values[1] < 0) {
                return std::nullopt;
            }
            next.copies = static_cast<std::uint32_t>(values[0]);
            next.every = static_cast<std::uint64_t>(values[1]);
        } else if (own != 0) {
            return std::nullopt;
        }
        at += own;
        edits.push_back(std::move(next));
    }
    return edits;
}

/// What a sound is tuned with. No map: it is not tuned.
struct Tuning {
    std::shared_ptr<const tune::PitchMap> pitch;
    std::vector<tune::NoteMove> moves;
};

/// Whether a number is the index of a mark: whole, and not negative.
bool isIndex(jdouble value) {
    return value >= 0.0 && value <= std::numeric_limits<std::uint32_t>::max() && value == std::floor(value);
}

/// The four arrays of a sound: nothing if only some are null, their sizes do not match or an index is none. All four
/// null: not tuned.
std::optional<Tuning> tuningFrom(JNIEnv* env, jdoubleArray marks, jfloatArray pitches, jdoubleArray notes,
                                 jfloatArray moves, jint sampleRate, jlong frames) {
    if (marks == nullptr && pitches == nullptr && notes == nullptr && moves == nullptr) {
        return Tuning{};
    }
    if (marks == nullptr || pitches == nullptr || notes == nullptr || moves == nullptr) {
        return std::nullopt;
    }
    const jsize numMarks = env->GetArrayLength(marks);
    const jsize numNoteNumbers = env->GetArrayLength(notes);
    const jsize numNotes = numNoteNumbers / 4;
    if (env->GetArrayLength(pitches) != numMarks || numNoteNumbers % 4 != 0 ||
        env->GetArrayLength(moves) != 2 * numNotes) {
        return std::nullopt;
    }
    std::shared_ptr<tune::PitchMap> map = std::make_shared<tune::PitchMap>();
    map->sampleRate = static_cast<std::uint32_t>(sampleRate);
    map->numFrames = static_cast<std::uint64_t>(frames);
    map->marks.resize(static_cast<std::size_t>(numMarks));
    env->GetDoubleArrayRegion(marks, 0, numMarks, map->marks.data());
    map->pitches.resize(static_cast<std::size_t>(numMarks));
    env->GetFloatArrayRegion(pitches, 0, numMarks, map->pitches.data());
    Tuning tuning;
    for (jsize i = 0; i < numNotes; ++i) {
        jdouble note[4] = {};
        env->GetDoubleArrayRegion(notes, 4 * i, 4, note);
        if (!isIndex(note[0]) || !isIndex(note[1])) {
            return std::nullopt;
        }
        map->notes.push_back(
            {static_cast<std::uint32_t>(note[0]), static_cast<std::uint32_t>(note[1]), note[2], note[3] != 0.0});
        jfloat move[2] = {};
        env->GetFloatArrayRegion(moves, 2 * i, 2, move);
        tuning.moves.push_back({move[0], move[1]});
    }
    tuning.pitch = std::move(map);
    return tuning;
}

/// A whole number from `lowest` to kLargestFrame; false for NaN.
bool isWhole(jdouble value, double lowest) {
    return value >= lowest && value <= kLargestFrame && value == std::floor(value);
}

/// `until`, then `at`, `shift` and `match` of each splice. Null: nothing planned. Nothing: the size is wrong or a number
/// is none. Whether the splices are those of a sound, the library checks.
std::optional<tempo::SplicePlan> planFrom(JNIEnv* env, jdoubleArray numbers) {
    tempo::SplicePlan plan;
    if (numbers == nullptr) {
        return plan;
    }
    const jsize size = env->GetArrayLength(numbers);
    if (size < 1 || (size - 1) % 3 != 0 || (size - 1) / 3 > kMostSplices) {
        return std::nullopt;
    }
    jdouble until = 0.0;
    env->GetDoubleArrayRegion(numbers, 0, 1, &until);
    if (!isWhole(until, 0.0)) {
        return std::nullopt;
    }
    plan.until = static_cast<std::uint64_t>(until);
    plan.splices.resize(static_cast<std::size_t>((size - 1) / 3));
    jsize at = 1;
    for (tempo::Splice& splice : plan.splices) {
        jdouble values[3] = {};
        env->GetDoubleArrayRegion(numbers, at, 3, values);
        at += 3;
        if (!isWhole(values[0], 0.0) || !isWhole(values[1], -kLargestFrame) || !(values[2] >= 0.0 && values[2] <= 1.0)) {
            return std::nullopt;
        }
        splice = {static_cast<std::uint64_t>(values[0]), static_cast<std::int64_t>(values[1]),
                  static_cast<float>(values[2])};
    }
    return plan;
}

/// Null: nothing planned and no memory for it in Java, which then throws there.
jdoubleArray planArrayOf(JNIEnv* env, const tempo::SplicePlan& plan) {
    std::vector<jdouble> numbers{static_cast<jdouble>(plan.until)};
    numbers.reserve(1 + 3 * plan.splices.size());
    for (const tempo::Splice& splice : plan.splices) {
        numbers.push_back(static_cast<jdouble>(splice.at));
        numbers.push_back(static_cast<jdouble>(splice.shift));
        numbers.push_back(static_cast<jdouble>(splice.match));
    }
    const jsize size = static_cast<jsize>(numbers.size());
    jdoubleArray array = env->NewDoubleArray(size);
    if (array != nullptr) {
        env->SetDoubleArrayRegion(array, 0, size, numbers.data());
    }
    return array;
}

/// `sound` and `heard` of each node. Nothing: the size is wrong or a number is negative. Whether the nodes are those of
/// a sound, the library checks.
std::optional<std::vector<tempo::Node>> nodesFrom(JNIEnv* env, jlongArray numbers) {
    const jsize size = env->GetArrayLength(numbers);
    if (size % 2 != 0 || size / 2 > kMostNodes) {
        return std::nullopt;
    }
    std::vector<tempo::Node> nodes(static_cast<std::size_t>(size / 2));
    jsize at = 0;
    for (tempo::Node& node : nodes) {
        jlong values[2] = {};
        env->GetLongArrayRegion(numbers, at, 2, values);
        at += 2;
        if (values[0] < 0 || values[1] < 0) {
            return std::nullopt;
        }
        node = {static_cast<std::uint64_t>(values[0]), static_cast<std::uint64_t>(values[1])};
    }
    return nodes;
}

/// What Kotlin says of one sound, but its start and level.
struct SoundArrays {
    jbyteArray path;
    jint sampleRate;
    jlong frames;
    jlongArray edits;
    jdoubleArray marks;
    jfloatArray pitches;
    jdoubleArray notes;
    jfloatArray moves;
    jint tempo;
    jdoubleArray plan;
    jlongArray nodes;
};

/// Nothing: a number is negative, or the edits, the tuning, the plan or the nodes of the sound are refused.
std::optional<MixWriter::Sound> soundFrom(JNIEnv* env, const SoundArrays& arrays) {
    std::optional<std::vector<edit::Edit>> edits = editsFrom(env, arrays.edits);
    if (arrays.sampleRate < 0 || arrays.frames < 0 || arrays.tempo < 0 || !edits) {
        return std::nullopt;
    }
    std::optional<Tuning> tuning = tuningFrom(env, arrays.marks, arrays.pitches, arrays.notes, arrays.moves,
                                              arrays.sampleRate, arrays.frames);
    std::optional<tempo::SplicePlan> plan = planFrom(env, arrays.plan);
    std::optional<std::vector<tempo::Node>> nodes = nodesFrom(env, arrays.nodes);
    if (!tuning || !plan || !nodes) {
        return std::nullopt;
    }
    return MixWriter::Sound{pathFromUtf8(env, arrays.path),
                            static_cast<std::uint32_t>(arrays.sampleRate),
                            static_cast<std::uint64_t>(arrays.frames),
                            0,
                            0.0f,
                            std::move(*edits),
                            std::move(tuning->pitch),
                            std::move(tuning->moves),
                            static_cast<std::uint32_t>(arrays.tempo),
                            std::move(*plan),
                            std::move(*nodes)};
}

/// The element `index` of an array of arrays. The caller deletes the local reference.
template <typename Array>
Array elementOf(JNIEnv* env, jobjectArray arrays, jsize index) {
    return static_cast<Array>(env->GetObjectArrayElement(arrays, index));
}

/// Empty: the arrays do not say the same number of sounds, a number is negative or the edits, the tuning, the plan or
/// the nodes of a sound are refused.
std::vector<MixWriter::Sound> soundsFrom(JNIEnv* env, jobjectArray paths, jintArray sampleRates,
                                         jlongArray recordedFrames, jobjectArray edits, jobjectArray marks,
                                         jobjectArray pitches, jobjectArray notes, jobjectArray moves,
                                         jlongArray starts, jfloatArray levelsDb, jintArray tempos,
                                         jobjectArray plans, jobjectArray nodes) {
    const jsize count = env->GetArrayLength(paths);
    if (env->GetArrayLength(sampleRates) != count || env->GetArrayLength(recordedFrames) != count ||
        env->GetArrayLength(edits) != count || env->GetArrayLength(marks) != count ||
        env->GetArrayLength(pitches) != count || env->GetArrayLength(notes) != count ||
        env->GetArrayLength(moves) != count || env->GetArrayLength(starts) != count ||
        env->GetArrayLength(levelsDb) != count || env->GetArrayLength(tempos) != count ||
        env->GetArrayLength(plans) != count || env->GetArrayLength(nodes) != count) {
        return {};
    }
    std::vector<MixWriter::Sound> sounds;
    sounds.reserve(static_cast<std::size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        SoundArrays arrays{elementOf<jbyteArray>(env, paths, i), 0, 0, elementOf<jlongArray>(env, edits, i),
                           elementOf<jdoubleArray>(env, marks, i), elementOf<jfloatArray>(env, pitches, i),
                           elementOf<jdoubleArray>(env, notes, i), elementOf<jfloatArray>(env, moves, i), 0,
                           elementOf<jdoubleArray>(env, plans, i), elementOf<jlongArray>(env, nodes, i)};
        jlong start = 0;
        jfloat levelDb = 0.0f;
        env->GetIntArrayRegion(sampleRates, i, 1, &arrays.sampleRate);
        env->GetLongArrayRegion(recordedFrames, i, 1, &arrays.frames);
        env->GetIntArrayRegion(tempos, i, 1, &arrays.tempo);
        env->GetLongArrayRegion(starts, i, 1, &start);
        env->GetFloatArrayRegion(levelsDb, i, 1, &levelDb);
        std::optional<MixWriter::Sound> sound = soundFrom(env, arrays);
        for (jobject local : {static_cast<jobject>(arrays.path), static_cast<jobject>(arrays.edits),
                              static_cast<jobject>(arrays.marks), static_cast<jobject>(arrays.pitches),
                              static_cast<jobject>(arrays.notes), static_cast<jobject>(arrays.moves),
                              static_cast<jobject>(arrays.plan), static_cast<jobject>(arrays.nodes)}) {
            env->DeleteLocalRef(local);
        }
        if (start < 0 || !sound) {
            return {};
        }
        sound->start = static_cast<std::uint64_t>(start);
        sound->levelDb = levelDb;
        sounds.push_back(std::move(*sound));
    }
    return sounds;
}

/// The edits of one sound that is read. Throws std::invalid_argument.
std::vector<edit::Edit> readEditsFrom(JNIEnv* env, jlongArray numbers) {
    std::optional<std::vector<edit::Edit>> edits = editsFrom(env, numbers);
    if (!edits) {
        throw std::invalid_argument("edits refused");
    }
    return std::move(*edits);
}

/// Null: no memory for it in Java, which throws there.
jfloatArray floatArrayOf(JNIEnv* env, const std::vector<float>& values) {
    const jsize length = static_cast<jsize>(values.size());
    jfloatArray array = env->NewFloatArray(length);
    if (array != nullptr) {
        env->SetFloatArrayRegion(array, 0, length, values.data());
    }
    return array;
}

/// Null for the Java side: refused.
jfloatArray shapeOf(JNIEnv* env, jbyteArray path, jlongArray edits, jlongArray facts) {
    const TrackShape shape = readTrack(pathFromUtf8(env, path), readEditsFrom(env, edits));
    const jlong values[4] = {static_cast<jlong>(shape.sampleRate), static_cast<jlong>(shape.recordedFrames),
                             static_cast<jlong>(shape.numFrames), static_cast<jlong>(shape.minFrames)};
    env->SetLongArrayRegion(facts, 0, 4, values);
    return floatArrayOf(env, shape.peaks);
}

jfloatArray loudnessPowersOf(JNIEnv* env, jbyteArray path, jlongArray edits, jintArray facts) {
    if (env->GetArrayLength(facts) < 1) {
        throw std::invalid_argument("no room for the rate");
    }
    const TrackLoudness loudness = readLoudness(pathFromUtf8(env, path), readEditsFrom(env, edits));
    const jint rate = static_cast<jint>(loudness.sampleRate);
    env->SetIntArrayRegion(facts, 0, 1, &rate);
    return floatArrayOf(env, loudness.powers);
}

/// `work()`, or null and one log line: no C++ exception may cross JNI.
template <typename Work>
jfloatArray readOrNull(const char* failure, Work&& work) noexcept {
    try {
        return work();
    } catch (const std::invalid_argument&) {
        logFailure(platform::log(), failure, "std::invalid_argument");
    } catch (const io::WavError&) {
        logFailure(platform::log(), failure, "WavError");
    } catch (const std::system_error&) {
        logFailure(platform::log(), failure, "std::system_error");
    } catch (const std::bad_alloc&) {
        logFailure(platform::log(), failure, "std::bad_alloc");
    } catch (...) {
        logFailure(platform::log(), failure, "unknown exception");
    }
    return nullptr;
}

}  // namespace

extern "C" {

JNIEXPORT jfloatArray JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativeRead(JNIEnv* env, jclass,
                                                                                           jbyteArray path,
                                                                                           jlongArray edits,
                                                                                           jlongArray facts) {
    return readOrNull("track cannot be read", [&] { return shapeOf(env, path, edits, facts); });
}

JNIEXPORT jfloatArray JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativeLoudness(JNIEnv* env, jclass,
                                                                                               jbyteArray path,
                                                                                               jlongArray edits,
                                                                                               jintArray facts) {
    return readOrNull("loudness cannot be read", [&] { return loudnessPowersOf(env, path, edits, facts); });
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativeOpen(
    JNIEnv* env, jclass, jobjectArray paths, jintArray sampleRates, jlongArray recordedFrames, jobjectArray edits,
    jobjectArray marks, jobjectArray pitches, jobjectArray notes, jobjectArray moves, jlongArray starts,
    jfloatArray levelsDb, jint sampleRate, jlong first, jlong end, jbyteArray target, jboolean durable,
    jintArray tempos, jobjectArray plans, jobjectArray nodes) {
    try {
        if (sampleRate < 0 || first < 0 || end < 0) {
            throw std::invalid_argument("a negative number");
        }
        std::unique_ptr<MixWriter> writer = std::make_unique<MixWriter>(
            soundsFrom(env, paths, sampleRates, recordedFrames, edits, marks, pitches, notes, moves, starts, levelsDb,
                       tempos, plans, nodes),
            static_cast<std::uint32_t>(sampleRate), pathFromUtf8(env, target), durable == JNI_TRUE,
            MixWriter::Range{static_cast<std::uint64_t>(first), static_cast<std::uint64_t>(end)});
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

JNIEXPORT jint JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativeStep(JNIEnv*, jclass, jlong handle) {
    try {
        return writerFromHandle(handle).step() == MixWriter::Step::Done ? kDone : kMore;
    } catch (const mix::SoundReadError& error) {
        return failedStep("SoundReadError", kSoundGone + static_cast<jint>(error.index()));
    } catch (const std::invalid_argument&) {
        return failedStep("std::invalid_argument", kNotWritten);  // nothing in the range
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

JNIEXPORT jfloat JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativeTurnedDownDb(JNIEnv*, jclass,
                                                                                              jlong handle) {
    return writerFromHandle(handle).turnedDownDb();
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativeClose(JNIEnv*, jclass, jlong handle) {
    delete &writerFromHandle(handle);
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativePermille(JNIEnv*, jclass, jlong handle) {
    return writerFromHandle(handle).permille();
}

JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativeSplices(JNIEnv* env, jclass,
                                                                                               jlong handle,
                                                                                               jint sound) {
    return platform::orFallback("splices not kept", static_cast<jdoubleArray>(nullptr), [&]() -> jdoubleArray {
        const tempo::SplicePlan& plan = writerFromHandle(handle).splices(static_cast<std::size_t>(sound));
        return plan.until == 0 ? nullptr : planArrayOf(env, plan);
    });
}

JNIEXPORT jlong JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativePlanOpen(
    JNIEnv* env, jclass, jbyteArray path, jint sampleRate, jlong recordedFrames, jlongArray edits, jdoubleArray marks,
    jfloatArray pitches, jdoubleArray notes, jfloatArray moves, jint tempoOfSound, jdoubleArray plan,
    jlongArray nodes) {
    try {
        std::optional<MixWriter::Sound> sound = soundFrom(
            env, {path, sampleRate, recordedFrames, edits, marks, pitches, notes, moves, tempoOfSound, plan, nodes});
        if (!sound) {
            throw std::invalid_argument("a sound is refused");
        }
        return reinterpret_cast<jlong>(std::make_unique<SplicePlanner>(std::move(*sound)).release());
    } catch (const std::invalid_argument&) {
        logFailure(platform::log(), "splices refused", "std::invalid_argument");
    } catch (const std::bad_alloc&) {
        logFailure(platform::log(), "splices not planned", "std::bad_alloc");
    } catch (...) {
        logFailure(platform::log(), "splices not planned", "unknown exception");
    }
    return 0;
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativePlanStep(JNIEnv*, jclass, jlong handle) {
    const char* errorClass = "unknown exception";
    try {
        return plannerFromHandle(handle).step() ? kPlanComplete : kPlanMore;
    } catch (const mix::SoundReadError&) {
        errorClass = "SoundReadError";
    } catch (const std::invalid_argument&) {
        errorClass = "std::invalid_argument";
    } catch (const std::bad_alloc&) {
        errorClass = "std::bad_alloc";
    } catch (...) {
    }
    logFailure(platform::log(), "splices not planned", errorClass);
    return kPlanFailed;
}

JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativePlanSplices(JNIEnv* env, jclass,
                                                                                                   jlong handle) {
    return platform::orFallback("splices not kept", static_cast<jdoubleArray>(nullptr),
                                [&] { return planArrayOf(env, plannerFromHandle(handle).splices()); });
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_tracks_NativeTrackEngine_nativePlanClose(JNIEnv*, jclass,
                                                                                         jlong handle) {
    delete &plannerFromHandle(handle);
}

}  // extern "C"
