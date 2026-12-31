// JNI glue: NativeBeatEngine.kt <-> RisesFinder, findBeats, match, matchSections, matchLines, apartFrom and
// beatsOfMarks. Keep it thin: no logic here.
// Compiled into each app's JNI library, as JniBridge.cpp is.
//
// The beats cross JNI as one array of numbers, laid out as in NativeBeatEngine.kt:
//   the number of grids, then for each grid: first, period, strength, between, steady (0 or 1), lines per minute,
//   the number of beats, time and count of each, the number of lines, the time of each.
// The lines are in seconds of the sound of the rises; Kotlin turns them into frames of the recording.
// The beats of marks are unsure and next (NaN: none), apart, slowest, fastest, split (NaN: none), the length of the
// first of the two arrays that follow, then the array above with one grid, that of the marks, and again with one grid,
// the known beats, each with its own lines.
// Sections are their number, then for each: seconds, tempo, kept (0 or 1) and the array above.
//
// The message of a failure can hold a path, so only the class of an exception is logged.

#include "JniFinder.hpp"
#include "JniSupport.hpp"

#include "muffledduck/beat/Beats.hpp"
#include "muffledduck/beat/Lines.hpp"
#include "muffledduck/beat/Marks.hpp"
#include "muffledduck/beat/Match.hpp"
#include "muffledduck/beat/Sections.hpp"
#include "muffledduck/beat/Split.hpp"
#include "muffledduck/bridge/RisesFinder.hpp"

#include <jni.h>

#include <cmath>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <optional>
#include <span>
#include <stdexcept>
#include <vector>

using muffledduck::bridge::logFailure;
using muffledduck::bridge::RisesFinder;
namespace beat = muffledduck::beat;
namespace platform = muffledduck::bridge::jni;

namespace {

/// Null: no memory, and Java has its exception.
jdoubleArray doubles(JNIEnv* env, const std::vector<jdouble>& values) {
    const jsize length = static_cast<jsize>(values.size());
    jdoubleArray array = env->NewDoubleArray(length);
    if (array != nullptr) {
        env->SetDoubleArrayRegion(array, 0, length, values.data());
    }
    return array;
}

[[nodiscard]] std::vector<double> timesOf(JNIEnv* env, jdoubleArray array) {
    std::vector<double> times(static_cast<std::size_t>(env->GetArrayLength(array)));
    env->GetDoubleArrayRegion(array, 0, static_cast<jsize>(times.size()), times.data());
    return times;
}

/// `linesOfGrid` gives the lines to draw for a grid.
template <typename LinesOf>
std::vector<jdouble> numbersOf(const beat::Beats& beats, const LinesOf& linesOfGrid) {
    std::vector<jdouble> numbers{static_cast<jdouble>(beats.grids.size())};
    for (const beat::Grid& grid : beats.grids) {
        numbers.insert(numbers.end(), {grid.first, grid.period, grid.strength, grid.between, grid.steady ? 1.0 : 0.0,
                                       beat::linesPerMinute(grid), static_cast<jdouble>(grid.beats.size())});
        for (const beat::Beat& each : grid.beats) {
            numbers.insert(numbers.end(), {each.time, each.count});
        }
        const std::vector<double> lines = linesOfGrid(grid);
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

    [[nodiscard]] std::vector<beat::Section> sections() {
        std::vector<beat::Section> sections(count());
        for (beat::Section& section : sections) {
            section.length = next();
            const double tempo = next();
            // A number out of range cannot be converted; matchSections refuses what no section has.
            if (!(tempo >= 0.0 && tempo <= std::numeric_limits<std::int32_t>::max())) {
                throw std::invalid_argument("a tempo that no section has");
            }
            section.tempo = static_cast<std::uint32_t>(tempo);
            section.kept = next() != 0.0;
            section.beats = beats();
        }
        return sections;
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
                                                                                    jbyteArray path, jint sampleRate,
                                                                                    jlong recordedFrames) {
    return platform::openFinder<RisesFinder>(env, path, sampleRate, recordedFrames, "rises refused",
                                             "rises not opened");
}

JNIEXPORT jint JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeStep(JNIEnv*, jclass, jlong handle) {
    return platform::stepFinder<RisesFinder>(handle, "rises cannot be made");
}

JNIEXPORT jfloatArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeRises(JNIEnv* env, jclass,
                                                                                           jlong handle) {
    const std::vector<float>& values = platform::finderFromHandle<RisesFinder>(handle).values();
    const jsize length = static_cast<jsize>(values.size());
    jfloatArray array = env->NewFloatArray(length);
    if (array != nullptr) {
        env->SetFloatArrayRegion(array, 0, length, values.data());
    }
    return array;
}

JNIEXPORT void JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeClose(JNIEnv*, jclass, jlong handle) {
    platform::closeFinder<RisesFinder>(handle);
}

JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeBeats(JNIEnv* env, jclass,
                                                                                            jfloatArray rises) {
    return platform::orFallback("beats not found", jdoubleArray{nullptr}, [env, rises] {
        std::vector<float> values(static_cast<std::size_t>(env->GetArrayLength(rises)));
        env->GetFloatArrayRegion(rises, 0, static_cast<jsize>(values.size()), values.data());
        return doubles(env, numbersOf(beat::findBeats(values), beat::linesOf));
    });
}

/// `found`: the beats of the track, or null; its strongest grid is used. Null: failed.
JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeMarked(
    JNIEnv* env, jclass, jdoubleArray marks, jdoubleArray found, jdouble likely, jdouble soundSeconds,
    jboolean neighbor) {
    return platform::orFallback("beats not marked", jdoubleArray{nullptr}, [&] {
        if (!std::isfinite(soundSeconds)) {
            throw std::invalid_argument("a length that no sound has");
        }
        std::vector<double> times(static_cast<std::size_t>(env->GetArrayLength(marks)));
        env->GetDoubleArrayRegion(marks, 0, static_cast<jsize>(times.size()), times.data());
        const beat::Beats theirs = found != nullptr ? Numbers(env, found).beats() : beat::Beats{};
        const beat::MarkedBeats marked = beat::beatsOfMarks(
            times, theirs.grids.empty() ? nullptr : &theirs.grids.front(), likely, soundSeconds, neighbor == JNI_TRUE);
        constexpr double kNone = std::numeric_limits<double>::quiet_NaN();
        // Only two marks or more have a BPM; the beats of the grid of one are not marks.
        const std::optional<std::size_t> split =
            marked.slowest > 0.0 ? beat::whereToSplit(marked.grid.beats) : std::nullopt;
        std::vector<jdouble> numbers{marked.unsure.value_or(kNone), marked.next.value_or(kNone), marked.apart,
                                     marked.slowest, marked.fastest,
                                     split.has_value() ? marked.grid.beats[*split].time : kNone};
        const auto across = [soundSeconds](const beat::Grid& each) { return beat::linesAcross(each, soundSeconds); };
        const std::vector<jdouble> grid = numbersOf(beat::Beats{{marked.grid}}, across);
        const std::vector<jdouble> known = numbersOf(beat::Beats{{marked.known}}, across);
        numbers.push_back(static_cast<jdouble>(grid.size()));
        numbers.insert(numbers.end(), grid.begin(), grid.end());
        numbers.insert(numbers.end(), known.begin(), known.end());
        return doubles(env, numbers);
    });
}

/// Empty: not sure. Otherwise tempo, start, apart, the grid of the reference, that of the track, count. Null: failed.
JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeMatch(
    JNIEnv* env, jclass, jdoubleArray reference, jint referenceTempo, jdouble referenceStart, jdoubleArray track,
    jint trackTempo, jdouble trackStart, jboolean trackFromMarks) {
    return platform::orFallback("beats not matched", jdoubleArray{nullptr}, [&] {
        if (referenceTempo <= 0 || trackTempo <= 0 || !std::isfinite(referenceStart) || !std::isfinite(trackStart)) {
            throw std::invalid_argument("a tempo or a start that no track has");
        }
        const beat::Beats theirs = Numbers(env, reference).beats();
        const beat::Beats ours = Numbers(env, track).beats();
        const std::optional<beat::Matched> matched =
            beat::match({theirs, static_cast<std::uint32_t>(referenceTempo), referenceStart},
                        {ours, static_cast<std::uint32_t>(trackTempo), trackStart}, trackFromMarks == JNI_TRUE);
        if (!matched.has_value()) {
            return doubles(env, {});
        }
        return doubles(env, {static_cast<jdouble>(matched->tempo), matched->start, matched->apart,
                             static_cast<jdouble>(matched->referenceGrid), static_cast<jdouble>(matched->trackGrid),
                             matched->count});
    });
}

/// Empty: not sure. Otherwise the start, the tempo of each section, then how far apart each one stays. Null: failed.
JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeMatchSections(
    JNIEnv* env, jclass, jdoubleArray reference, jdouble referenceStart, jdoubleArray track, jdouble trackStart) {
    return platform::orFallback("sections not matched", jdoubleArray{nullptr}, [&] {
        if (!std::isfinite(referenceStart) || !std::isfinite(trackStart)) {
            throw std::invalid_argument("a start that no track has");
        }
        const beat::Beats theirs = beat::asOne(Numbers(env, reference).sections());
        const std::vector<beat::Section> ours = Numbers(env, track).sections();
        const std::optional<beat::MatchedSections> matched =
            beat::matchSections({theirs, 10000, referenceStart}, ours, trackStart);
        if (!matched.has_value()) {
            return doubles(env, {});
        }
        std::vector<jdouble> numbers{matched->start};
        numbers.insert(numbers.end(), matched->tempos.begin(), matched->tempos.end());
        numbers.insert(numbers.end(), matched->apart.begin(), matched->apart.end());
        return doubles(env, numbers);
    });
}

/// `leader`: sections, as matchSections takes its reference; `leaderMarks`: its marks, seconds as heard from its start.
/// Empty: not sure. Otherwise tempo, start, most, the lines of the leader for one period of it, the grid of the track,
/// count, the number of bends, time and by of each, the number of beats left out, the time
/// of each. Null: failed.
JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeMatchLines(
    JNIEnv* env, jclass, jdoubleArray leader, jdouble leaderStart, jdoubleArray track, jint trackTempo,
    jdouble trackStart, jdoubleArray marks, jboolean bend, jdoubleArray leaderMarks) {
    return platform::orFallback("lines not matched", jdoubleArray{nullptr}, [&] {
        if (trackTempo <= 0 || !std::isfinite(leaderStart) || !std::isfinite(trackStart)) {
            throw std::invalid_argument("a tempo or a start that no track has");
        }
        const beat::Beats theirs = beat::asOne(Numbers(env, leader).sections());
        const beat::Beats ours = Numbers(env, track).beats();
        const std::vector<double> times = timesOf(env, marks);
        const std::vector<double> theirMarks = timesOf(env, leaderMarks);
        const std::optional<beat::LineMatch> matched = beat::matchLines(
            {theirs, 10000, leaderStart}, {ours, static_cast<std::uint32_t>(trackTempo), trackStart}, times,
            bend == JNI_TRUE, theirMarks);
        if (!matched.has_value()) {
            return doubles(env, {});
        }
        const beat::Grid& lines = theirs.grids[matched->leaderGrid];
        std::vector<jdouble> numbers{static_cast<jdouble>(matched->tempo),
                                     matched->start,
                                     matched->most,
                                     std::round(beat::linesPerMinute(lines) * lines.period / 60.0),
                                     static_cast<jdouble>(matched->trackGrid),
                                     matched->count,
                                     static_cast<jdouble>(matched->bends.size())};
        for (const beat::Bend& each : matched->bends) {
            numbers.push_back(each.time);
            numbers.push_back(each.by);
        }
        numbers.push_back(static_cast<jdouble>(matched->leftOut.size()));
        numbers.insert(numbers.end(), matched->leftOut.begin(), matched->leftOut.end());
        return doubles(env, numbers);
    });
}

/// Empty: no beats in one of them. Otherwise most, known, few (0 or 1), then the times of those far off. Null: failed.
JNIEXPORT jdoubleArray JNICALL Java_com_muffledduck_app_tracks_NativeBeatEngine_nativeApartFrom(
    JNIEnv* env, jclass, jdoubleArray leader, jdouble leaderStart, jdoubleArray track, jint trackTempo,
    jdouble trackStart, jdoubleArray leaderMarks) {
    return platform::orFallback("beats not compared", jdoubleArray{nullptr}, [&] {
        if (trackTempo <= 0 || !std::isfinite(leaderStart) || !std::isfinite(trackStart)) {
            throw std::invalid_argument("a tempo or a start that no track has");
        }
        const beat::Beats theirs = beat::asOne(Numbers(env, leader).sections());
        const beat::Beats ours = Numbers(env, track).beats();
        const std::optional<beat::Apart> apart = beat::apartFrom(
            {theirs, 10000, leaderStart}, {ours, static_cast<std::uint32_t>(trackTempo), trackStart},
            timesOf(env, leaderMarks));
        if (!apart.has_value()) {
            return doubles(env, {});
        }
        std::vector<jdouble> numbers{apart->most, static_cast<jdouble>(apart->known), apart->few ? 1.0 : 0.0};
        numbers.insert(numbers.end(), apart->far.begin(), apart->far.end());
        return doubles(env, numbers);
    });
}

}  // extern "C"
