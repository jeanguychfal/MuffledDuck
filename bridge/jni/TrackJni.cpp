// JNI glue: NativeTrackEngine.kt <-> readTrack, readLoudness and MixWriter (the tracks). Keep it thin: no logic here.
// Compiled into each app's JNI library, as JniBridge.cpp is.
//
// The message of a failure can hold a path, so only the class of an exception is logged.

#include "JniSupport.hpp"

#include "muffledduck/bridge/MixWriter.hpp"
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
using muffledduck::bridge::TrackLoudness;
using muffledduck::bridge::TrackShape;
using muffledduck::bridge::jni::pathFromUtf8;
namespace edit = muffledduck::edit;
namespace io = muffledduck::io;
namespace mix = muffledduck::mix;
namespace tune = muffledduck::tune;
namespace platform = muffledduck::bridge::jni;

namespace {

// As MixStep in Kotlin; a sound that cannot be read is kSoundGone plus its index.
constexpr jint kMore = 0;
constexpr jint kDone = 1;
constexpr jint kNotWritten = 2;
constexpr jint kSoundGone = 3;

MixWriter& writerFromHandle(jlong handle) {
    return *reinterpret_cast<MixWriter*>(handle);  // NOLINT(performance-no-int-to-ptr)
}

jint failedStep(const char* errorClass, jint code) noexcept {
    logFailure(platform::log(), "mix failed", errorClass);
    return code;
}

/// The `count` / 3 gains of a Volume, from `at` on: first, end, hundredths of dB. Nothing: a negative frame. The
/// library checks the rest, the gains in dB too: no whole number that is out of range comes back into it as a float.
std::optional<std::vector<edit::Gain>> gainsFrom(JNIEnv* env, jlongArray numbers, jsize at, jsize count) {
    std::vector<edit::Gain> gains(static_cast<std::size_t>(count / 3));
    for (edit::Gain& gain : gains) {
        jlong values[3] = {};
        env->GetLongArrayRegion(numbers, at, 3, values);
        at += 3;
        if (values[0] < 0 || values[1] < 0) {
            return std::nullopt;
        }
        gain = {{static_cast<std::uint64_t>(values[0]), static_cast<std::uint64_t>(values[1])},
                static_cast<float>(values[2]) / 100.0f};
    }
    return gains;
}

/// For each edit: kind, first, end, count, then `count` numbers. 2 for Repeat (copies, every), 3 for each gain of a
/// Volume, 0 for the others. Nothing: numbers missing or left over, a negative one but a gain, an unknown kind or a
/// count that is not that of the kind.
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
            std::optional<std::vector<edit::Gain>> gains =
                own % 3 == 0 ? gainsFrom(env, numbers, at, own) : std::nullopt;
            if (!gains) {
                return std::nullopt;
            }
            next.gains = std::move(*gains);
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

/// Empty: the arrays do not say the same number of sounds, a number is negative or the edits or the tuning of a sound
/// are refused.
std::vector<MixWriter::Sound> soundsFrom(JNIEnv* env, jobjectArray paths, jintArray sampleRates,
                                         jlongArray recordedFrames, jobjectArray edits, jobjectArray marks,
                                         jobjectArray pitches, jobjectArray notes, jobjectArray moves,
                                         jlongArray starts, jfloatArray levelsDb) {
    const jsize count = env->GetArrayLength(paths);
    if (env->GetArrayLength(sampleRates) != count || env->GetArrayLength(recordedFrames) != count ||
        env->GetArrayLength(edits) != count || env->GetArrayLength(marks) != count ||
        env->GetArrayLength(pitches) != count || env->GetArrayLength(notes) != count ||
        env->GetArrayLength(moves) != count || env->GetArrayLength(starts) != count ||
        env->GetArrayLength(levelsDb) != count) {
        return {};
    }
    std::vector<MixWriter::Sound> sounds(static_cast<std::size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        jint sampleRate = 0;
        jlong frames = 0;
        jlong start = 0;
        jfloat levelDb = 0.0f;
        env->GetIntArrayRegion(sampleRates, i, 1, &sampleRate);
        env->GetLongArrayRegion(recordedFrames, i, 1, &frames);
        env->GetLongArrayRegion(starts, i, 1, &start);
        env->GetFloatArrayRegion(levelsDb, i, 1, &levelDb);
        const jlongArray numbers = static_cast<jlongArray>(env->GetObjectArrayElement(edits, i));
        std::optional<std::vector<edit::Edit>> soundEdits = editsFrom(env, numbers);
        env->DeleteLocalRef(numbers);
        if (sampleRate < 0 || frames < 0 || start < 0 || !soundEdits) {
            return {};
        }
        const jdoubleArray soundMarks = static_cast<jdoubleArray>(env->GetObjectArrayElement(marks, i));
        const jfloatArray soundPitches = static_cast<jfloatArray>(env->GetObjectArrayElement(pitches, i));
        const jdoubleArray soundNotes = static_cast<jdoubleArray>(env->GetObjectArrayElement(notes, i));
        const jfloatArray soundMoves = static_cast<jfloatArray>(env->GetObjectArrayElement(moves, i));
        std::optional<Tuning> tuning =
            tuningFrom(env, soundMarks, soundPitches, soundNotes, soundMoves, sampleRate, frames);
        env->DeleteLocalRef(soundMarks);
        env->DeleteLocalRef(soundPitches);
        env->DeleteLocalRef(soundNotes);
        env->DeleteLocalRef(soundMoves);
        if (!tuning) {
            return {};
        }
        const jbyteArray path = static_cast<jbyteArray>(env->GetObjectArrayElement(paths, i));
        sounds[static_cast<std::size_t>(i)] = {pathFromUtf8(env, path),
                                               static_cast<std::uint32_t>(sampleRate),
                                               static_cast<std::uint64_t>(frames),
                                               static_cast<std::uint64_t>(start),
                                               levelDb,
                                               std::move(*soundEdits),
                                               std::move(tuning->pitch),
                                               std::move(tuning->moves)};
        env->DeleteLocalRef(path);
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
    jfloatArray levelsDb, jint sampleRate, jlong first, jlong end, jbyteArray target, jboolean durable) {
    try {
        if (sampleRate < 0 || first < 0 || end < 0) {
            throw std::invalid_argument("a negative number");
        }
        std::unique_ptr<MixWriter> writer = std::make_unique<MixWriter>(
            soundsFrom(env, paths, sampleRates, recordedFrames, edits, marks, pitches, notes, moves, starts, levelsDb),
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

}  // extern "C"
