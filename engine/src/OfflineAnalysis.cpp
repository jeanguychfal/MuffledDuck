#include "muffledduck/engine/OfflineAnalysis.hpp"

#include "muffledduck/dsp/NoteMath.hpp"
#include "muffledduck/engine/AnalysisEngine.hpp"

#include <algorithm>
#include <memory>

namespace muffledduck::engine {

std::vector<TimedReading> analyzeRecording(std::span<const float> mono, double sampleRate,
                                           profiles::InstrumentId instrument, double a4Hz) {
    // The engine is large (triple-buffered spectra): keep it off the stack.
    auto engine = std::make_unique<AnalysisEngine>(sampleRate);
    engine->setInstrument(instrument);
    engine->setA4Hz(a4Hz);

    std::vector<TimedReading> readings;
    const std::size_t hop = static_cast<std::size_t>(sampleRate / AnalysisEngine::kFramesPerSecond);
    for (std::size_t start = 0; start + hop <= mono.size(); start += hop) {
        engine->onAudio(mono.subspan(start, hop));
        if (engine->analyzeOnce() && engine->pollTuner()) {
            readings.push_back({static_cast<double>(start + hop) / sampleRate, engine->tuner()});
        }
    }
    return readings;
}

std::optional<RecordingSummary> summarize(const std::vector<TimedReading>& readings, double a4Hz) {
    std::vector<float> frequencies;
    for (const TimedReading& timed : readings) {
        if (timed.reading.hasPitch) {
            frequencies.push_back(timed.reading.frequencyHz);
        }
    }
    if (frequencies.empty()) {
        return std::nullopt;
    }
    const auto middle = frequencies.begin() + static_cast<std::ptrdiff_t>(frequencies.size() / 2);
    std::nth_element(frequencies.begin(), middle, frequencies.end());
    RecordingSummary summary;
    summary.frequencyHz = *middle;
    const dsp::NotePosition note = dsp::nearestNote(summary.frequencyHz, a4Hz);
    summary.midi = note.midi;
    summary.cents = note.cents;
    summary.voicedFrames = frequencies.size();
    summary.totalFrames = readings.size();
    return summary;
}

}  // namespace muffledduck::engine
