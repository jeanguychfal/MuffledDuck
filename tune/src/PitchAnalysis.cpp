#include "muffledduck/tune/PitchAnalysis.hpp"

#include "NoteSplitter.hpp"
#include "PeriodMarks.hpp"
#include "PitchPath.hpp"

#include <algorithm>
#include <cstddef>
#include <stdexcept>
#include <utility>
#include <vector>

namespace muffledduck::tune {
namespace {

constexpr std::uint32_t kMinRate = 8000;
constexpr std::uint32_t kMaxRate = 192000;
constexpr float kFramesShare = 0.8f;      ///< Of the progress.
constexpr float kAudibleRms = 0.001f;     ///< Below it there is no sound.
constexpr std::size_t kLoudPercent = 95;  ///< The percentile taken as the level of the recording.
constexpr float kSoundOfLoud = 0.03f;     ///< A frame has sound above this much of that level.

[[nodiscard]] std::uint32_t checkedRate(std::uint32_t sampleRate) {
    if (sampleRate < kMinRate || sampleRate > kMaxRate) {
        throw std::invalid_argument("PitchAnalysis: sample rate outside 8000 to 192000 Hz");
    }
    return sampleRate;
}

/// The frames that have sound.
[[nodiscard]] std::size_t countSoundFrames(std::span<const PathFrame> frames) {
    std::vector<float> audible;
    for (const PathFrame& frame : frames) {
        if (frame.rms > kAudibleRms) {
            audible.push_back(frame.rms);
        }
    }
    if (audible.empty()) {
        return 0;
    }
    const auto loud = audible.begin() + static_cast<std::ptrdiff_t>(audible.size() * kLoudPercent / 100);
    std::nth_element(audible.begin(), loud, audible.end());
    const float floor = std::max(kAudibleRms, kSoundOfLoud * *loud);
    return static_cast<std::size_t>(
        std::count_if(frames.begin(), frames.end(), [floor](const PathFrame& frame) { return frame.rms > floor; }));
}

}  // namespace

struct PitchAnalysis::State {
    State(core::ISampleSource& source, std::uint32_t rate) : sound(source), path(source, rate) {
        map.sampleRate = rate;
        map.numFrames = source.numFrames();
    }

    /// The marks and the notes of one run.
    void analyzeRun(FrameRun run) {
        const std::size_t phrasesBefore = found.phrases.size();
        appendRunMarks(sound, map.sampleRate, path.hop(), path.frames(), run, found);
        for (std::size_t i = phrasesBefore; i < found.phrases.size(); ++i) {
            const std::size_t first = map.notes.size();
            appendNotes(found.marks, found.pitches, found.phrases[i], map.sampleRate, map.notes);
            for (std::size_t n = first; n < map.notes.size(); ++n) {
                const Note& note = map.notes[n];
                map.clearSeconds += (found.marks[note.endMark - 1] - found.marks[note.firstMark]) / map.sampleRate;
            }
        }
    }

    core::ISampleSource& sound;
    PitchPath path;
    PeriodMarks found;
    PitchMap map;
    std::vector<FrameRun> runs;
    std::size_t nextRun = 0;
    float progress = 0.0f;
    bool framesRead = false;
    bool pathFound = false;
    bool done = false;
};

PitchAnalysis::PitchAnalysis(core::ISampleSource& sound, std::uint32_t sampleRate)
    : m_state(std::make_unique<State>(sound, checkedRate(sampleRate))) {}

PitchAnalysis::~PitchAnalysis() = default;

bool PitchAnalysis::step() {
    State& state = *m_state;
    if (state.done) {
        return true;
    }
    if (!state.framesRead) {
        state.framesRead = state.path.readFrames();
        state.progress =
            kFramesShare * static_cast<float>(state.path.framesDone()) / static_cast<float>(state.path.frames().size());
        return false;
    }
    if (!state.pathFound) {
        state.path.findPath();
        state.runs = findRuns(state.path.frames());
        state.map.soundSeconds =
            static_cast<double>(countSoundFrames(state.path.frames())) * state.path.hop() / state.map.sampleRate;
        state.pathFound = true;
    } else {
        const FrameRun run = state.runs[state.nextRun];
        state.analyzeRun(run);
        ++state.nextRun;
        const float place = static_cast<float>(run.end) / static_cast<float>(state.path.frames().size());
        state.progress = kFramesShare + (1.0f - kFramesShare) * place;
    }
    if (state.nextRun == state.runs.size()) {
        state.map.marks = std::move(state.found.marks);
        state.map.pitches = std::move(state.found.pitches);
        state.progress = 1.0f;
        state.done = true;
    }
    return state.done;
}

float PitchAnalysis::progress() const noexcept { return m_state->progress; }

const PitchMap& PitchAnalysis::map() const noexcept { return m_state->map; }

}  // namespace muffledduck::tune
