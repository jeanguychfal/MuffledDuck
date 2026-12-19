#pragma once

#include "Arguments.hpp"

#include "muffledduck/dsp/SignalGenerator.hpp"
#include "muffledduck/profiles/InstrumentProfile.hpp"

#include <string>

namespace muffledduck::cli {

/// `pitch FILE.wav`: the note of a recording (or of every frame with --frames).
int runPitch(Arguments& args);
/// `tuner`: live tuner in the terminal, from the microphone, a WAV file or a test tone.
int runTuner(Arguments& args);
/// Original commands: process a WAV through the Gain plugin, or generate a test tone.
int runProcess(Arguments& args);

// Shared option parsing.
profiles::InstrumentId instrumentOption(Arguments& args);
double a4Option(Arguments& args);
/// --timbre sine|guitar|sax|piano at the given frequency.
dsp::SignalSpec timbreSpec(const std::string& timbre, double frequencyHz);

}  // namespace muffledduck::cli
