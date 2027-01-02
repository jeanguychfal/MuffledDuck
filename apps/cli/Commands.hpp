#pragma once

#include "Arguments.hpp"

#include "muffledduck/dsp/SignalGenerator.hpp"
#include "muffledduck/profiles/InstrumentProfile.hpp"

#include <cstdint>
#include <filesystem>
#include <string>
#include <vector>

namespace muffledduck::cli {

/// `pitch FILE.wav`: the note of a recording (or of every frame with --frames).
int runPitch(Arguments& args);
/// `tuner`: live tuner in the terminal, from the microphone, a WAV file or a test tone.
int runTuner(Arguments& args);
/// Original commands: process a WAV through the Gain plugin, or generate a test tone.
int runProcess(Arguments& args);
/// `stretch IN.wav FOLDER`: the same seconds of a take at several tempos, to listen to (ADR 0018).
int runStretch(Arguments& args);
/// `match LEADER.wav [TRACK.wav ...] FOLDER`: the beats of the takes, and each track bent onto the lines of the leader,
/// to listen to (ADR 0019 and 0024).
int runMatch(Arguments& args);

// Files that the Product Owner listens to, of `stretch` and of `match` (ADR 0018 and 0019).
struct TrialFile {
    std::string name;  ///< With .wav.
    std::vector<float> samples;
};
/// Writes them into `folder` as mono 24-bit WAV files, all turned down alike if one would pass the maximum. Replaces
/// nothing and writes all or none. Throws std::runtime_error.
void writeTrialFiles(const std::filesystem::path& folder, std::vector<TrialFile>& files, std::uint32_t sampleRate);

// Shared option parsing.
profiles::InstrumentId instrumentOption(Arguments& args);
double a4Option(Arguments& args);
/// --timbre sine|guitar|sax|piano at the given frequency.
dsp::SignalSpec timbreSpec(const std::string& timbre, double frequencyHz);

}  // namespace muffledduck::cli
