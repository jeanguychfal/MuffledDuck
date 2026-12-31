// The files with which the Product Owner judges the beats found and the match (ADR 0019, The trial; ADR 0024).
//
//   muffledduck-cli match LEADER.wav [TRACK.wav ...] FOLDER [--start SECONDS]
//
// Each track is bent onto the lines of the leader, which does not change.

#include "Commands.hpp"

#include "muffledduck/beat/Beats.hpp"
#include "muffledduck/beat/Lines.hpp"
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
constexpr std::size_t kPairsPerSecond = 20;  ///< A pair of nodes of fewer frames than such a part is joined.

struct Options {
    std::vector<std::filesystem::path> takes;  ///< The leader, then the tracks.
    std::filesystem::path folder;
    double start = 0.0;  ///< Of the tracks, seconds after the start of the leader, as recorded.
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
    if (files.size() < 2) {
        throw UsageError("match needs WAV files and a folder");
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

/// The nodes with which a sound of `frames` is heard as `match` bends it.
[[nodiscard]] std::vector<tempo::Node> nodesOf(const beat::LineMatch& match, std::uint64_t frames,
                                               std::uint32_t sampleRate) {
    const std::vector<beat::Bend>& bends = match.bends;
    // How much later than at one speed, in seconds at 100%, less what the start has already.
    const auto later = [&bends](std::size_t i) { return bends[i].by - bends.front().by; };
    const auto node = [&match, sampleRate](std::uint64_t sound, double by) {
        const double heard = (static_cast<double>(sound) + by * sampleRate) * 10000.0 / match.tempo;
        return tempo::Node{sound, static_cast<std::uint64_t>(std::llround(std::max(0.0, heard)))};
    };
    const std::uint64_t shortest = sampleRate / kPairsPerSecond;
    std::vector<tempo::Node> nodes{{0, 0}};
    for (std::size_t i = 0; i < bends.size(); ++i) {
        const std::uint64_t sound = static_cast<std::uint64_t>(std::llround(bends[i].time * sampleRate));
        if (sound >= nodes.back().sound + shortest && sound + shortest <= frames) {
            nodes.push_back(node(sound, later(i)));
        }
    }
    nodes.push_back(node(frames, bends.empty() ? 0.0 : later(bends.size() - 1)));
    return nodes;
}

/// "0:07.4".
[[nodiscard]] std::string clockOf(double seconds) {
    char text[32];
    const long long tenths = std::llround(seconds * 10.0);
    std::snprintf(text, sizeof(text), "%lld:%02lld.%lld", tenths / 600, tenths / 10 % 60, tenths % 10);
    return text;
}

/// What was done to a track, in a few words.
[[nodiscard]] std::string saidOf(const Take& leader, const Take& track, const beat::LineMatch& match, double start) {
    char text[256];
    std::snprintf(text, sizeof(text),
                  ": %.1f BPM onto %.1f, tempo %.2f%%, start %.2f s, largest stretch %.1f%% more, %zu beats left out",
                  beat::linesPerMinute(track.beats.grids[match.trackGrid]),
                  beat::linesPerMinute(leader.beats.grids[match.leaderGrid]), match.tempo / 100.0, start,
                  100.0 * match.most, match.leftOut.size());
    std::string said = track.name + text;
    for (std::size_t i = 0; i < match.leftOut.size(); ++i) {
        said += (i == 0 ? ", at " : ", ") + clockOf(match.leftOut[i]);
    }
    return said;
}

/// The leader and each track as played and, when sure, bent onto its lines; each bent track alone, and all together.
/// Every file begins at the same time.
void together(const std::vector<Take>& takes, double start, std::vector<TrialFile>& files,
              std::vector<std::string>& lines) {
    const Take& leader = takes.front();
    const std::uint32_t sampleRate = leader.sampleRate;
    const double leaderStart = kRoom + std::max(0.0, -start);
    const double trackStart = leaderStart + start;
    std::vector<std::optional<beat::LineMatch>> matches;
    double origin = std::min(leaderStart, trackStart);
    for (std::size_t i = 1; i < takes.size(); ++i) {
        matches.push_back(beat::matchLines({leader.beats, tempo::kSameTempo, leaderStart},
                                           {takes[i].beats, tempo::kSameTempo, trackStart}, {}, true));
        if (matches.back().has_value()) {
            origin = std::min(origin, matches.back()->start);
        }
    }

    std::vector<float> all;
    place(all, leader.samples, leaderStart - origin, sampleRate);
    for (std::size_t i = 1; i < takes.size(); ++i) {
        const Take& track = takes[i];
        const std::string name = leader.name + " + " + track.name;
        std::vector<float> before;
        place(before, leader.samples, leaderStart - origin, sampleRate);
        place(before, track.samples, trackStart - origin, sampleRate);
        files.push_back({name + " before.wav", std::move(before)});

        const std::optional<beat::LineMatch>& matched = matches[i - 1];
        if (!matched.has_value()) {
            lines.push_back(name + ": not sure, no match");
            continue;
        }
        tempo::TempoSource source(std::make_unique<Samples>(track.samples), sampleRate,
                                  nodesOf(*matched, track.samples.size(), sampleRate));
        std::vector<float> bent(static_cast<std::size_t>(source.numFrames()));
        source.read(0, bent);
        std::vector<float> alone;
        place(alone, bent, matched->start - origin, sampleRate);
        files.push_back({track.name + " bent.wav", std::move(alone)});
        std::vector<float> after;
        place(after, leader.samples, leaderStart - origin, sampleRate);
        place(after, bent, matched->start - origin, sampleRate);
        files.push_back({name + " matched.wav", std::move(after)});
        place(all, bent, matched->start - origin, sampleRate);
        lines.push_back(saidOf(leader, track, *matched, matched->start - leaderStart));
    }
    if (takes.size() > 2) {
        files.push_back({"all matched.wav", std::move(all)});
    }
}

void matchTakes(const Options& options) {
    std::vector<Take> takes;
    for (const std::filesystem::path& path : options.takes) {
        takes.push_back(readTake(path));
        if (takes.back().sampleRate != takes.front().sampleRate) {
            throw std::runtime_error("the takes have different sample rates");
        }
        for (std::size_t i = 0; i + 1 < takes.size(); ++i) {
            if (takes[i].name == takes.back().name) {
                throw std::runtime_error("the takes need different file names");
            }
        }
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
    if (takes.size() > 1) {
        together(takes, options.start, files, lines);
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
