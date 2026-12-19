#include "Commands.hpp"

#include "muffledduck/audio/WavFileSource.hpp"
#include "muffledduck/dsp/NoteMath.hpp"
#include "muffledduck/engine/OfflineAnalysis.hpp"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <iostream>
#include <optional>
#include <string>
#include <vector>

namespace muffledduck::cli {
namespace {

std::string formatNote(int midi, double frequencyHz, double cents) {
    char text[64];
    std::snprintf(text, sizeof(text), "%-4s %8.2f Hz  %+4.0f cents", dsp::noteName(midi).c_str(), frequencyHz, cents);
    return text;
}

}  // namespace

int runPitch(Arguments& args) {
    const profiles::InstrumentId instrument = instrumentOption(args);
    const double a4 = a4Option(args);
    const bool perFrame = args.flag("--frames");
    const std::vector<std::string> files = args.positionals();
    if (files.empty()) {
        throw UsageError("pitch needs at least one WAV file");
    }
    const profiles::InstrumentProfile& profile = profiles::profileFor(instrument);

    int status = EXIT_SUCCESS;
    for (const std::string& file : files) {
        double sampleRate = 0.0;
        const std::vector<float> mono = audio::WavFileSource::readMono(file, sampleRate);
        const std::vector<engine::TimedReading> readings = engine::analyzeRecording(mono, sampleRate, instrument, a4);

        if (perFrame) {
            for (const engine::TimedReading& timed : readings) {
                const engine::TunerReading& r = timed.reading;
                std::printf("%7.3f s  ", timed.timeSeconds);
                if (r.hasPitch) {
                    std::printf("%s  conf %.2f  level %5.1f dB\n", formatNote(r.midi, r.frequencyHz, r.cents).c_str(),
                                static_cast<double>(r.confidence), static_cast<double>(r.levelDb));
                } else {
                    std::printf("--   (no pitch)                level %5.1f dB\n", static_cast<double>(r.levelDb));
                }
            }
        }

        const std::optional<engine::RecordingSummary> summary = engine::summarize(readings, a4);
        std::cout << file << ": ";
        if (!summary) {
            std::cout << "no pitch found\n";
            status = EXIT_FAILURE;
            continue;
        }
        std::cout << formatNote(summary->midi, summary->frequencyHz, summary->cents);
        if (profile.transpositionSemitones != 0) {
            std::cout << "  (written " << dsp::noteName(profiles::writtenMidi(profile, summary->midi)) << " for "
                      << profile.key << ")";
        }
        const profiles::GuitarStringMatch string = profiles::nearestGuitarString(summary->frequencyHz, a4);
        if (profile.showsGuitarStrings && profiles::isTuningString(string)) {
            std::printf("  (string %d %s %+.0f cents)", string.stringNumber, dsp::noteName(string.midi).c_str(),
                        string.cents);
        }
        std::cout << "  [" << summary->voicedFrames << "/" << summary->totalFrames << " frames voiced]\n";
    }
    return status;
}

}  // namespace muffledduck::cli
