// The files with which the Product Owner judges the beats found and the match (ADR 0019, The trial).
//
//   muffledduck-cli match REFERENCE.wav [TRACK.wav] FOLDER [--start SECONDS]

#include "Commands.hpp"

#include "muffledduck/beat/Beats.hpp"
#include "muffledduck/beat/Match.hpp"
#include "muffledduck/beat/Rises.hpp"
#include "muffledduck/io/WavReader.hpp"
#include "muffledduck/tempo/TempoSource.hpp"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <exception>
#include <iostream>
#include <memory>
#include <optional>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace muffledduck::cli {
namespace {

constexpr double kRoom = 2.0;  ///< Seconds before both takes, so that the trial is never stopped at 0:00.
constexpr double kTickHz = 1500.0;
constexpr double kTickDecay = 0.006;
constexpr double kTickSeconds = 0.03;

struct Options {
    std::vector<std::filesystem::path> takes;  ///< One, or the reference and the track.
    std::filesystem::path folder;
    double start = 0.0;  ///< Of the track, seconds after the start of the reference, as recorded.
};

struct Take {
    std::string name;
    std::vector<float> samples;
    std::uint32_t sampleRate = 0;
    beat::Beats beats;
};

class Samples final : public core::ISampleSource {
public:
    explicit Samples(const std::vector<float>& samples) : m_samples(samples) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

private:
    const std::vector<float>& m_samples;  ///< Outlives this.
};

[[nodiscard]] Options parse(Arguments& args) {
    Options options;
    const std::optional<double> start = args.number("--start");
    options.start = start.value_or(0.0);
    const std::vector<std::string> files = args.positionals();
    if (files.size() != 2 && files.size() != 3) {
        throw UsageError("match needs one or two WAV files and a folder");
    }
    if (start.has_value() && files.size() == 2) {
        throw UsageError("--start needs two takes");
    }
    if (!std::isfinite(options.start) || std::fabs(options.start) > 3600.0) {
        throw UsageError("--start must be a number of seconds, an hour at most");
    }
    options.takes.assign(files.begin(), files.end() - 1);
    options.folder = files.back();
    return options;
}

[[nodiscard]] Take readTake(const std::filesystem::path& path) {
    io::WavReader file(path);
    Take take;
    take.name = path.stem().string();
    take.sampleRate = file.sampleRate();
    take.samples.resize(static_cast<std::size_t>(file.numFrames()));
    file.read(0, take.samples);

    Samples sound(take.samples);
    beat::Rises rises(sound, take.sampleRate);
    while (!rises.step()) {
    }
    take.beats = beat::findBeats(rises.values());
    return take;
}

/// The take with a soft tick at each line of its strongest count. `ticks` gets their number.
[[nodiscard]] std::vector<float> withTicks(const Take& take, std::size_t& ticks) {
    float peak = 0.0f;
    for (const float sample : take.samples) {
        peak = std::max(peak, std::fabs(sample));
    }
    dsp::SignalSpec spec = dsp::SignalSpec::sine(kTickHz, std::clamp(0.5f * peak, 0.05f, 0.25f));
    spec.decaySeconds = kTickDecay;
    const std::vector<float> tick =
        dsp::generateSignal(spec, take.sampleRate, static_cast<std::size_t>(kTickSeconds * take.sampleRate));

    std::vector<float> out = take.samples;
    ticks = 0;
    for (const double line : beat::linesOf(take.beats.grids.front())) {
        const long long at = std::llround(line * take.sampleRate);
        const std::size_t first = static_cast<std::size_t>(std::max(0LL, at));
        if (first >= out.size()) {
            continue;
        }
        ++ticks;
        for (std::size_t i = 0; i < tick.size() && first + i < out.size(); ++i) {
            out[first + i] += tick[i];
        }
    }
    return out;
}

/// Adds `samples` to `mix` from `seconds` on.
void place(std::vector<float>& mix, const std::vector<float>& samples, double seconds, std::uint32_t sampleRate) {
    const std::size_t first = static_cast<std::size_t>(std::llround(std::max(0.0, seconds) * sampleRate));
    mix.resize(std::max(mix.size(), first + samples.size()), 0.0f);
    for (std::size_t i = 0; i < samples.size(); ++i) {
        mix[first + i] += samples[i];
    }
}

/// The two takes together, as played and, when sure, after Match. `line` gets what was found.
void together(const Take& reference, const Take& track, double start, std::vector<TrialFile>& files,
              std::string& line) {
    const double referenceStart = kRoom + std::max(0.0, -start);
    const double trackStart = referenceStart + start;
    const std::optional<beat::Matched> matched =
        beat::match({reference.beats, tempo::kSameTempo, referenceStart}, {track.beats, tempo::kSameTempo, trackStart});

    // Both files begin with the first sound of either, and at the same time of the reference.
    double origin = std::min(referenceStart, trackStart);
    if (matched.has_value()) {
        origin = std::min(origin, matched->start);
    }
    const std::string name = reference.name + " + " + track.name;
    const std::uint32_t sampleRate = reference.sampleRate;

    std::vector<float> before;
    place(before, reference.samples, referenceStart - origin, sampleRate);
    place(before, track.samples, trackStart - origin, sampleRate);
    files.push_back({name + " before.wav", std::move(before)});

    if (!matched.has_value()) {
        line = name + ": not sure, no match";
        return;
    }
    tempo::TempoSource source(std::make_unique<Samples>(track.samples), sampleRate, matched->tempo);
    std::vector<float> stretched(static_cast<std::size_t>(source.numFrames()));
    source.read(0, stretched);
    std::vector<float> after;
    place(after, reference.samples, referenceStart - origin, sampleRate);
    place(after, stretched, matched->start - origin, sampleRate);
    files.push_back({name + " matched.wav", std::move(after)});

    char text[128];
    std::snprintf(text, sizeof(text), ": tempo %.2f%%, start %.2f s, largest distance %.3f s", matched->tempo / 100.0,
                  matched->start - referenceStart, matched->apart);
    line = name + text;
}

void matchTakes(const Options& options) {
    std::vector<Take> takes;
    for (const std::filesystem::path& path : options.takes) {
        takes.push_back(readTake(path));
    }
    if (takes.size() == 2 && takes[0].sampleRate != takes[1].sampleRate) {
        throw std::runtime_error("the two takes have different sample rates");
    }
    if (takes.size() == 2 && takes[0].name == takes[1].name) {
        throw std::runtime_error("the two takes need different file names");
    }

    std::vector<TrialFile> files;
    std::vector<std::string> lines;
    for (const Take& take : takes) {
        if (take.beats.grids.empty()) {
            lines.push_back(take.name + ": no clear beat");
            continue;
        }
        std::size_t ticks = 0;
        files.push_back({take.name + " beats.wav", withTicks(take, ticks)});
        const beat::Grid& grid = take.beats.grids.front();
        char text[128];
        std::snprintf(text, sizeof(text), ": %.1f BPM, strength %.2f, %zu beats, clear", beat::linesPerMinute(grid),
                      static_cast<double>(grid.strength), ticks);
        lines.push_back(take.name + text);
    }
    if (takes.size() == 2) {
        std::string line;
        together(takes[0], takes[1], options.start, files, line);
        lines.push_back(line);
    }

    if (!files.empty()) {
        writeTrialFiles(options.folder, files, takes.front().sampleRate);
    }
    for (const std::string& line : lines) {
        std::cout << line << '\n';
    }
}

}  // namespace

int runMatch(Arguments& args) {
    try {
        matchTakes(parse(args));
    } catch (const std::exception& error) {
        std::cerr << "error: " << error.what() << '\n';  // one line, also for a wrong option
        return EXIT_FAILURE;
    }
    return EXIT_SUCCESS;
}

}  // namespace muffledduck::cli
