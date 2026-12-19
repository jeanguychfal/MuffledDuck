#include "Commands.hpp"

#include <optional>

namespace muffledduck::cli {

profiles::InstrumentId instrumentOption(Arguments& args) {
    const std::string key = args.option("--instrument").value_or("guitar");
    const std::optional<profiles::InstrumentId> id = profiles::instrumentFromKey(key);
    if (!id) {
        throw UsageError("unknown instrument '" + key + "' (guitar, tenor-sax, piano)");
    }
    return *id;
}

double a4Option(Arguments& args) {
    const double a4 = args.number("--a4").value_or(440.0);
    if (a4 < profiles::kMinA4Hz || a4 > profiles::kMaxA4Hz) {
        throw UsageError("--a4 must be between 430 and 450 Hz");
    }
    return a4;
}

dsp::SignalSpec timbreSpec(const std::string& timbre, double frequencyHz) {
    if (timbre == "sine") {
        return dsp::SignalSpec::sine(frequencyHz);
    }
    if (timbre == "guitar") {
        return dsp::SignalSpec::guitarLike(frequencyHz);
    }
    if (timbre == "sax") {
        return dsp::SignalSpec::saxLike(frequencyHz);
    }
    if (timbre == "piano") {
        return dsp::SignalSpec::pianoLike(frequencyHz);
    }
    throw UsageError("unknown timbre '" + timbre + "' (sine, guitar, sax, piano)");
}

}  // namespace muffledduck::cli
