// The original commands: run a WAV file through the Gain plugin, or generate a test tone.
//
//   muffledduck-cli --gain-db -6 input.wav output.wav
//   muffledduck-cli --tone 440 --seconds 2 [--timbre sine|guitar|sax|piano] output.wav

#include "Commands.hpp"

#include "muffledduck/core/AudioBuffer.hpp"
#include "muffledduck/core/ProcessorChain.hpp"
#include "muffledduck/core/SineGenerator.hpp"
#include "muffledduck/io/WavFile.hpp"
#include "muffledduck/plugins/Gain.hpp"

#include <algorithm>
#include <cstdlib>
#include <iostream>
#include <memory>
#include <optional>
#include <string>
#include <vector>

namespace muffledduck::cli {

namespace {

struct Options {
    float gainDb = 0.0f;
    std::optional<float> toneHz;
    std::string timbre = "sine";
    double seconds = 2.0;
    std::vector<std::string> files;
};

Options parse(Arguments& args) {
    Options options;
    options.gainDb = static_cast<float>(args.number("--gain-db").value_or(0.0));
    if (const std::optional<double> tone = args.number("--tone")) {
        options.toneHz = static_cast<float>(*tone);
    }
    options.timbre = args.option("--timbre").value_or("sine");
    options.seconds = args.number("--seconds").value_or(2.0);
    options.files = args.positionals();
    const std::size_t expectedFiles = options.toneHz ? 1 : 2;
    if (options.files.size() != expectedFiles) {
        throw UsageError(options.toneHz ? "--tone needs one output file" : "needs an input and an output file");
    }
    return options;
}

int run(const Options& options) {
    constexpr std::size_t kBlockSize = 512;

    io::WavData input;
    core::ProcessorChain chain;
    (void)timbreSpec(options.timbre, 440.0);  // reject an unknown timbre before any work
    if (options.toneHz) {
        input.sampleRate = 48000.0;
        input.buffer.resize(2, static_cast<std::size_t>(options.seconds * input.sampleRate));
        if (options.timbre == "sine") {
            chain.add(std::make_unique<core::SineGenerator>(*options.toneHz, 0.5f));
        } else {
            // Instrument-like test tones (for trying `pitch` without a recording).
            dsp::SignalSpec spec = timbreSpec(options.timbre, *options.toneHz);
            spec.amplitude = 0.5f;
            const std::vector<float> tone = dsp::generateSignal(spec, input.sampleRate, input.buffer.numFrames());
            for (std::size_t ch = 0; ch < input.buffer.numChannels(); ++ch) {
                std::copy(tone.begin(), tone.end(), input.buffer.view().channel(ch).begin());
            }
        }
    } else {
        input = io::readWav(options.files.front());
    }
    chain.add(std::make_unique<plugins::Gain>(options.gainDb));

    chain.prepare({input.sampleRate, kBlockSize, input.buffer.numChannels()});

    // Feed the file through in host-sized blocks, exactly like a real-time host would.
    core::AudioBuffer block(input.buffer.numChannels(), kBlockSize);
    core::AudioBufferView whole = input.buffer.view();
    for (std::size_t start = 0; start < input.buffer.numFrames(); start += kBlockSize) {
        const std::size_t frames = std::min(kBlockSize, input.buffer.numFrames() - start);
        core::AudioBufferView view = block.view(frames);
        for (std::size_t ch = 0; ch < view.numChannels(); ++ch) {
            std::copy_n(whole.channel(ch).begin() + static_cast<std::ptrdiff_t>(start), frames, view.channel(ch).begin());
        }
        chain.process(view);
        for (std::size_t ch = 0; ch < view.numChannels(); ++ch) {
            std::copy_n(view.channel(ch).begin(), frames, whole.channel(ch).begin() + static_cast<std::ptrdiff_t>(start));
        }
    }

    io::writeWav(options.files.back(), input.buffer, input.sampleRate);
    std::cout << "wrote " << options.files.back() << " (" << input.buffer.numFrames() << " frames, "
              << input.buffer.numChannels() << " ch, " << input.sampleRate << " Hz)\n";
    return EXIT_SUCCESS;
}

}  // namespace

int runProcess(Arguments& args) {
    return run(parse(args));
}

}  // namespace muffledduck::cli
