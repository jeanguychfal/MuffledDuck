#include "Commands.hpp"

#include "muffledduck/audio/MiniaudioCaptureSource.hpp"
#include "muffledduck/audio/SyntheticSource.hpp"
#include "muffledduck/audio/WavFileSource.hpp"
#include "muffledduck/dsp/NoteMath.hpp"
#include "muffledduck/engine/TunerService.hpp"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <iostream>
#include <memory>
#include <string>
#include <thread>
#include <vector>

namespace muffledduck::cli {
namespace {

std::atomic<bool> g_stopRequested{false};

extern "C" void onInterrupt(int /*signal*/) {
    g_stopRequested = true;
}

/// "[--------|--^-----]": 41 columns for -50 .. +50 cents, '|' = in tune, '^' = the pitch.
std::string centsBar(double cents) {
    constexpr int kHalf = 20;
    std::string bar(2 * kHalf + 1, '-');
    bar[kHalf] = '|';
    const int position = kHalf + static_cast<int>(std::lround(std::clamp(cents, -50.0, 50.0) * kHalf / 50.0));
    bar[static_cast<std::size_t>(position)] = '^';
    return "[" + bar + "]";
}

std::string formatReading(const engine::TunerReading& r) {
    char line[200];
    if (!r.hasPitch) {
        std::string bar = centsBar(0.0);
        std::replace(bar.begin(), bar.end(), '^', '|');  // no marker when there is no pitch
        std::snprintf(line, sizeof(line), "--    %s   listening...       level %5.1f dB", bar.c_str(),
                      static_cast<double>(r.levelDb));
        return line;
    }
    const profiles::InstrumentProfile& profile = profiles::profileFor(r.instrument);
    // A transposing instrument reads its written note first: that is what the player sees on the page.
    const int shownMidi = profile.transpositionSemitones != 0 ? r.writtenMidi : r.midi;
    std::snprintf(line, sizeof(line), "%-5s %s %+4.0f c  %8.2f Hz", dsp::noteName(shownMidi).c_str(),
                  centsBar(r.cents).c_str(), static_cast<double>(r.cents), static_cast<double>(r.frequencyHz));
    std::string text = line;
    if (profile.transpositionSemitones != 0) {
        text += "  (concert " + dsp::noteName(r.midi) + ")";
    }
    if (r.guitarString != 0) {
        std::snprintf(line, sizeof(line), "  string %d %+4.0f c", r.guitarString, static_cast<double>(r.guitarStringCents));
        text += line;
    }
    if (!r.tuningAdvice) {
        text += "  (piano: note only)";
    }
    return text;
}

int listDevices() {
    const std::vector<audio::MiniaudioCaptureSource::DeviceInfo> devices =
        audio::MiniaudioCaptureSource::listCaptureDevices();
    if (devices.empty()) {
        std::cout << "no capture devices found\n";
        return EXIT_FAILURE;
    }
    for (std::size_t i = 0; i < devices.size(); ++i) {
        std::cout << "  " << i << ": " << devices[i].name << (devices[i].isDefault ? "  (default)" : "") << "\n";
    }
    return EXIT_SUCCESS;
}

}  // namespace

int runTuner(Arguments& args) {
    if (args.flag("--list-devices")) {
        (void)args.positionals();
        return listDevices();
    }
    const profiles::InstrumentId instrument = instrumentOption(args);
    const double a4 = a4Option(args);
    const std::optional<double> seconds = args.number("--seconds");
    const std::optional<double> synthHz = args.number("--synth");
    const std::string timbre = args.option("--timbre").value_or("sine");
    const std::optional<std::string> wav = args.option("--wav");
    const std::optional<double> device = args.number("--device");
    const bool oneLinePerReading = args.flag("--lines");
    if (!args.positionals().empty()) {
        throw UsageError("tuner takes no file arguments (use --wav FILE)");
    }

    std::unique_ptr<audio::IAudioSource> source;
    std::string description;
    if (synthHz) {
        source = std::make_unique<audio::SyntheticSource>(timbreSpec(timbre, *synthHz));
        char text[80];
        std::snprintf(text, sizeof(text), "test tone %.2f Hz (%s)", *synthHz, timbre.c_str());
        description = text;
    } else if (wav) {
        source = std::make_unique<audio::WavFileSource>(*wav, true);
        description = "file " + *wav + " (looping)";
    } else {
        std::optional<std::size_t> index;
        if (device) {
            index = static_cast<std::size_t>(*device);
        }
        source = std::make_unique<audio::MiniaudioCaptureSource>(index);
        description = "microphone";
    }
    const auto* microphone = dynamic_cast<const audio::MiniaudioCaptureSource*>(source.get());

    engine::TunerService service;
    service.engine().setInstrument(instrument);
    service.engine().setA4Hz(a4);
    if (!service.start(std::move(source))) {
        // The source was destroyed by the failed start: report through the service.
        std::cerr << "error: could not start the " << description << ": " << service.lastError() << "\n";
        return EXIT_FAILURE;
    }
    if (microphone != nullptr) {
        description += " \"" + microphone->deviceName() + "\"";
    }
    std::cout << "MuffledDuck tuner - " << profiles::profileFor(instrument).key << ", A4 = " << a4 << " Hz, "
              << description << ", " << service.engine().sampleRate() << " Hz\n"
              << "Press Ctrl+C to stop.\n";

    g_stopRequested = false;
    std::signal(SIGINT, onInterrupt);
    const auto start = std::chrono::steady_clock::now();
    std::size_t lastWidth = 0;
    while (!g_stopRequested.load()) {
        std::this_thread::sleep_for(std::chrono::milliseconds(50));  // ~20 refreshes per second
        if (service.engine().pollTuner()) {
            const std::string line = formatReading(service.engine().tuner());
            if (oneLinePerReading) {
                std::cout << line << "\n";
            } else {
                // Rewrite the same line; pad to erase what a longer previous line left behind.
                std::cout << '\r' << line << std::string(lastWidth > line.size() ? lastWidth - line.size() : 0, ' ')
                          << std::flush;
                lastWidth = line.size();
            }
        }
        const std::chrono::duration<double> elapsed = std::chrono::steady_clock::now() - start;
        if (seconds && elapsed.count() >= *seconds) {
            break;
        }
    }
    std::signal(SIGINT, SIG_DFL);
    service.stop();
    std::cout << "\nstopped (" << service.engine().droppedSamples() << " samples dropped)\n";
    return EXIT_SUCCESS;
}

}  // namespace muffledduck::cli
