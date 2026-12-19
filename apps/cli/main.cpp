// muffledduck-cli: runs a WAV file through the plugin chain, offline.
//
//   muffledduck-cli --gain-db -6 input.wav output.wav
//   muffledduck-cli --tone 440 --seconds 2 output.wav   (generate a test tone)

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

namespace {

using namespace muffledduck;

struct Options {
    float gainDb = 0.0f;
    std::optional<float> toneHz;
    double seconds = 2.0;
    std::vector<std::string> files;
};

void printUsage() {
    std::cerr << "usage: muffledduck-cli [--gain-db DB] INPUT.wav OUTPUT.wav\n"
                 "       muffledduck-cli [--gain-db DB] --tone HZ [--seconds S] OUTPUT.wav\n";
}

std::optional<Options> parse(int argc, char** argv) {
    Options options;
    const std::vector<std::string> args(argv + 1, argv + argc);
    for (std::size_t i = 0; i < args.size(); ++i) {
        const std::string& arg = args[i];
        const bool hasValue = i + 1 < args.size();
        if (arg == "--gain-db" && hasValue) {
            options.gainDb = std::stof(args[++i]);
        } else if (arg == "--tone" && hasValue) {
            options.toneHz = std::stof(args[++i]);
        } else if (arg == "--seconds" && hasValue) {
            options.seconds = std::stod(args[++i]);
        } else if (arg.starts_with("--")) {
            return std::nullopt;
        } else {
            options.files.push_back(arg);
        }
    }
    const std::size_t expectedFiles = options.toneHz ? 1 : 2;
    if (options.files.size() != expectedFiles) {
        return std::nullopt;
    }
    return options;
}

int run(const Options& options) {
    constexpr std::size_t kBlockSize = 512;

    io::WavData input;
    core::ProcessorChain chain;
    if (options.toneHz) {
        input.sampleRate = 48000.0;
        input.buffer.resize(2, static_cast<std::size_t>(options.seconds * input.sampleRate));
        chain.add(std::make_unique<core::SineGenerator>(*options.toneHz, 0.5f));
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

int main(int argc, char** argv) {
    try {
        const std::optional<Options> options = parse(argc, argv);
        if (!options) {
            printUsage();
            return EXIT_FAILURE;
        }
        return run(*options);
    } catch (const std::exception& error) {
        std::cerr << "error: " << error.what() << '\n';
        return EXIT_FAILURE;
    }
}
