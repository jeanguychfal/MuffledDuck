// The files with which the Product Owner judges the sound of another tempo (ADR 0018, The PO listens).
//
//   muffledduck-cli stretch IN.wav FOLDER [--tempo 95,97,103,105,110] [--from 0] [--seconds 30]

#include "Commands.hpp"

#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/io/WavReader.hpp"
#include "muffledduck/tempo/TempoSource.hpp"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <exception>
#include <iostream>
#include <memory>
#include <stdexcept>
#include <string>
#include <system_error>
#include <utility>
#include <vector>

namespace muffledduck::cli {
namespace {

constexpr float kMaximum = 8388607.0f / 8388608.0f;  ///< Of a 24-bit sample.

struct Options {
    std::filesystem::path take;
    std::filesystem::path folder;
    std::vector<std::uint32_t> tempos;  ///< Hundredths of a percent.
    double from = 0.0;                  ///< Seconds.
    double seconds = 30.0;
};

/// The part of a take that is stretched.
class TakePart final : public core::ISampleSource {
public:
    explicit TakePart(std::vector<float> samples) : m_samples(std::move(samples)) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

private:
    std::vector<float> m_samples;
};

[[nodiscard]] std::uint32_t parseTempo(const std::string& text) {
    std::size_t used = 0;
    double percent = 0.0;
    try {
        percent = std::stod(text, &used);
    } catch (const std::exception&) {
        used = 0;
    }
    if (used == 0 || used != text.size() || !(percent >= tempo::kSlowest / 100.0) ||
        !(percent <= tempo::kFastest / 100.0)) {
        throw UsageError("--tempo needs percentages from 70 to 150, got '" + text + "'");
    }
    return static_cast<std::uint32_t>(std::llround(percent * 100.0));
}

[[nodiscard]] std::vector<std::uint32_t> parseTempos(const std::string& list) {
    std::vector<std::uint32_t> tempos;
    std::size_t first = 0;
    while (first <= list.size()) {
        const std::size_t comma = std::min(list.find(',', first), list.size());
        const std::uint32_t value = parseTempo(list.substr(first, comma - first));
        // 100% is always written, as recorded.
        if (value != tempo::kSameTempo && std::find(tempos.begin(), tempos.end(), value) == tempos.end()) {
            tempos.push_back(value);
        }
        first = comma + 1;
    }
    return tempos;
}

[[nodiscard]] Options parse(Arguments& args) {
    Options options;
    options.tempos = parseTempos(args.option("--tempo").value_or("95,97,103,105,110"));
    options.from = args.number("--from").value_or(0.0);
    options.seconds = args.number("--seconds").value_or(30.0);
    const std::vector<std::string> files = args.positionals();
    if (files.size() != 2) {
        throw UsageError("stretch needs a WAV file and a folder");
    }
    if (!std::isfinite(options.from) || options.from < 0.0 || !std::isfinite(options.seconds) ||
        options.seconds <= 0.0) {
        throw UsageError("--from must be 0 or more and --seconds more than 0");
    }
    options.take = files[0];
    options.folder = files[1];
    return options;
}

[[nodiscard]] std::vector<float> readPart(const Options& options, std::uint32_t& sampleRate) {
    io::WavReader take(options.take);
    sampleRate = take.sampleRate();
    const double total = static_cast<double>(take.numFrames());
    const double first = std::round(options.from * sampleRate);
    if (first >= total) {
        throw std::runtime_error("--from is at or after the end of the take");
    }
    const double count = std::min(std::round(options.seconds * sampleRate), total - first);
    if (count < 1.0) {
        throw std::runtime_error("--seconds is less than one sample of the take");
    }
    std::vector<float> part(static_cast<std::size_t>(count));
    take.read(static_cast<std::uint64_t>(first), part);
    return part;
}

/// "095", "100", "097.5": the percentage in the name of a file.
[[nodiscard]] std::string label(std::uint32_t tempo) {
    char text[16];
    std::snprintf(text, sizeof(text), "%03u", tempo / 100);
    std::string result = text;
    if (tempo % 100 != 0) {
        std::snprintf(text, sizeof(text), ".%02u", tempo % 100);
        result += text;
        if (result.back() == '0') {
            result.pop_back();
        }
    }
    return result;
}

void stretch(const Options& options) {
    std::uint32_t sampleRate = 0;
    const std::vector<float> part = readPart(options, sampleRate);
    const std::string name = options.take.stem().string() + " ";

    std::vector<TrialFile> files{{name + label(tempo::kSameTempo) + ".wav", part}};
    std::vector<std::string> lines{files.back().name + ": as recorded, 0 splices"};
    for (const std::uint32_t wanted : options.tempos) {
        const std::chrono::steady_clock::time_point start = std::chrono::steady_clock::now();
        tempo::TempoSource source(std::make_unique<TakePart>(part), sampleRate, wanted);
        std::vector<float> samples(static_cast<std::size_t>(source.numFrames()));
        source.read(0, samples);
        const std::chrono::duration<double> taken = std::chrono::steady_clock::now() - start;

        files.push_back({name + label(wanted) + ".wav", std::move(samples)});
        char line[64];
        std::snprintf(line, sizeof(line), ": %zu splices, %.2f s", source.splices().splices.size(), taken.count());
        lines.push_back(files.back().name + line);
    }

    writeTrialFiles(options.folder, files, sampleRate);
    for (const std::string& line : lines) {
        std::cout << line << '\n';
    }
}

}  // namespace

void writeTrialFiles(const std::filesystem::path& folder, std::vector<TrialFile>& files, std::uint32_t sampleRate) {
    float loudest = 0.0f;
    for (const TrialFile& file : files) {
        // A link that leads nowhere is there too.
        if (std::filesystem::symlink_status(folder / file.name).type() != std::filesystem::file_type::not_found) {
            throw std::runtime_error("'" + (folder / file.name).string() + "' is already there: not replaced");
        }
        for (const float sample : file.samples) {
            loudest = std::max(loudest, std::fabs(sample));
        }
    }
    if (loudest > kMaximum) {
        const float gain = kMaximum / loudest;
        for (TrialFile& file : files) {
            for (float& sample : file.samples) {
                sample *= gain;
            }
        }
    }

    std::filesystem::create_directories(folder);
    std::size_t begun = 0;
    try {
        for (const TrialFile& file : files) {
            ++begun;
            io::WavAppender out(folder / file.name, sampleRate, io::WavAppender::Sync::OnRequest);
            out.append(file.samples);
        }
    } catch (...) {
        for (std::size_t i = 0; i < begun; ++i) {
            std::error_code ignored;
            std::filesystem::remove(folder / files[i].name, ignored);
        }
        throw;
    }
}

int runStretch(Arguments& args) {
    try {
        stretch(parse(args));
    } catch (const std::exception& error) {
        std::cerr << "error: " << error.what() << '\n';  // one line, also for a wrong option
        return EXIT_FAILURE;
    }
    return EXIT_SUCCESS;
}

}  // namespace muffledduck::cli
