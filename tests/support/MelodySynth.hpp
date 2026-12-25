#pragma once

// Test sounds whose pitch is known at every instant: a voice, a tenor sax and a plucked string (ADR 0013, Tests).

#include "muffledduck/core/ISampleSource.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <numbers>
#include <random>
#include <span>
#include <utility>
#include <vector>

namespace muffledduck::test {

/// Two notes without a gap between them are joined.
struct MelodyNote {
    double start = 0.0;  ///< Seconds.
    double end = 0.0;    ///< Seconds.
    double midi = 69.0;  ///< For A4 = 440 Hz.
    double vibratoCents = 0.0;
    double vibratoHz = 5.5;
    double scoopCents = 0.0;  ///< Added at the start, and gone after scoopSeconds: negative starts from below.
    double scoopSeconds = 0.08;
};

struct VoiceSettings {
    std::array<double, 4> formants{700.0, 1220.0, 2600.0, 3500.0};
    double jitter = 0.003;
    double shimmer = 0.03;
    double breath = 0.02;
};

/// A sound held in memory.
class MemorySound final : public core::ISampleSource {
public:
    explicit MemorySound(std::vector<float> samples) : m_samples(std::move(samples)) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

private:
    std::vector<float> m_samples;
};

/// Normal numbers, the same with every compiler (std::normal_distribution is not).
class NormalRandom {
public:
    explicit NormalRandom(std::uint32_t seed) : m_engine(seed) {}

    [[nodiscard]] double next() {
        const double radius = std::sqrt(-2.0 * std::log(uniform()));
        return radius * std::cos(2.0 * std::numbers::pi * uniform());
    }

private:
    [[nodiscard]] double uniform() { return (static_cast<double>(m_engine()) + 1.0) / 4294967297.0; }  // (0, 1)

    std::mt19937 m_engine;
};

[[nodiscard]] inline double midiToHz(double midi) { return 440.0 * std::pow(2.0, (midi - 69.0) / 12.0); }

inline void addNoise(std::vector<float>& samples, double level, std::uint32_t seed) {
    NormalRandom random(seed);
    for (float& sample : samples) {
        sample += static_cast<float>(level * random.next());
    }
}

namespace detail {

constexpr double kSlideSeconds = 0.030;
constexpr double kJoinedSeconds = 1e-9;

[[nodiscard]] inline bool joined(std::span<const MelodyNote> notes, std::size_t first) {
    return first + 1 < notes.size() && notes[first + 1].start - notes[first].end < kJoinedSeconds;
}

[[nodiscard]] inline double ownMidi(const MelodyNote& note, double seconds) {
    const double since = seconds - note.start;
    double midi = note.midi + note.vibratoCents / 100.0 * std::sin(2.0 * std::numbers::pi * note.vibratoHz * since);
    if (note.scoopCents != 0.0 && since < note.scoopSeconds) {
        midi += note.scoopCents / 100.0 * 0.5 * (1.0 + std::cos(std::numbers::pi * since / note.scoopSeconds));
    }
    return midi;
}

/// 0 to 1 over the slide centred on `boundary`.
[[nodiscard]] inline double slide(double seconds, double boundary) {
    const double x = std::clamp((seconds - boundary) / kSlideSeconds + 0.5, 0.0, 1.0);
    return 0.5 * (1.0 - std::cos(std::numbers::pi * x));
}

/// The level of the phrase at `seconds`, with a ramp at its start and its end. 0 between phrases.
[[nodiscard]] inline double gate(std::span<const MelodyNote> notes, double seconds, double ramp) {
    for (std::size_t i = 0; i < notes.size(); ++i) {
        const double start = notes[i].start;
        while (joined(notes, i)) {
            ++i;
        }
        const double end = notes[i].end;
        if (seconds >= start && seconds < end) {
            return std::min({1.0, (seconds - start) / ramp, (end - seconds) / ramp});
        }
    }
    return 0.0;
}

inline void finish(std::vector<float>& samples, std::uint32_t seed) {
    float loudest = 1e-9f;
    for (const float sample : samples) {
        loudest = std::max(loudest, std::fabs(sample));
    }
    for (float& sample : samples) {
        sample *= 0.5f / loudest;
    }
    addNoise(samples, 0.0003, seed + 1000);
}

}  // namespace detail

/// The pitch of the melody at `seconds`, with its vibrato, scoops and slides. -1 in silence.
[[nodiscard]] inline double midiAt(std::span<const MelodyNote> notes, double seconds) {
    for (std::size_t i = 0; i < notes.size(); ++i) {
        const MelodyNote& note = notes[i];
        // A joined note lasts until the next one starts: rounding must leave no instant between them.
        const double until = detail::joined(notes, i) ? notes[i + 1].start : note.end;
        if (seconds < note.start || seconds >= until) {
            continue;
        }
        double midi = detail::ownMidi(note, seconds);
        if (detail::joined(notes, i) && seconds > note.end - detail::kSlideSeconds / 2) {
            const double weight = detail::slide(seconds, note.end);
            midi = (1.0 - weight) * midi + weight * detail::ownMidi(notes[i + 1], notes[i + 1].start);
        }
        if (i > 0 && detail::joined(notes, i - 1) && seconds < note.start + detail::kSlideSeconds / 2) {
            const double weight = detail::slide(seconds, note.start);
            midi = (1.0 - weight) * detail::ownMidi(notes[i - 1], notes[i - 1].end) + weight * midi;
        }
        return midi;
    }
    return -1.0;
}

/// Glottal pulses through 4 formants, computed at 4 times the rate.
[[nodiscard]] inline std::vector<float> synthVoice(std::span<const MelodyNote> notes, double sampleRate, double seconds,
                                                   const VoiceSettings& settings = {}, std::uint32_t seed = 1) {
    constexpr int kOver = 4;
    constexpr std::array<double, 4> kBandwidths{80.0, 90.0, 120.0, 150.0};
    const double rate = sampleRate * kOver;
    NormalRandom random(seed);
    std::array<double, 4> y1{};
    std::array<double, 4> y2{};
    double phase = 0.0;
    double lengthFactor = 1.0;
    double levelFactor = 1.0;
    double previousFlow = 0.0;
    double low1 = 0.0;
    double low2 = 0.0;
    std::vector<float> out(static_cast<std::size_t>(seconds * sampleRate));
    for (std::size_t i = 0; i < out.size(); ++i) {
        const double time = static_cast<double>(i) / sampleRate;
        const double midi = midiAt(notes, time);
        const double gate = detail::gate(notes, time, 0.015);
        double sum = 0.0;
        for (int k = 0; k < kOver; ++k) {
            double flow = 0.0;
            if (midi >= 0.0) {
                phase += midiToHz(midi) / lengthFactor / rate;
                if (phase >= 1.0) {
                    phase -= 1.0;
                    lengthFactor = 1.0 + settings.jitter * random.next();
                    levelFactor = 1.0 + settings.shimmer * random.next();
                }
                if (phase < 0.4) {
                    flow = 0.5 * (1.0 - std::cos(std::numbers::pi * phase / 0.4));
                } else if (phase < 0.56) {
                    flow = std::cos(std::numbers::pi / 2.0 * (phase - 0.4) / 0.16);
                }
            } else {
                phase = 0.0;
            }
            double value = (flow - previousFlow) * rate / 4000.0 * levelFactor * gate;
            previousFlow = flow;
            value += settings.breath * random.next() * (0.3 + flow) * gate;
            for (std::size_t q = 0; q < settings.formants.size(); ++q) {
                const double r = std::exp(-std::numbers::pi * kBandwidths[q] / rate);
                const double a1 = 2.0 * r * std::cos(2.0 * std::numbers::pi * settings.formants[q] / rate);
                const double a2 = -r * r;
                const double y = (1.0 - a1 - a2) * value + a1 * y1[q] + a2 * y2[q];
                y2[q] = y1[q];
                y1[q] = y;
                value = y;
            }
            low1 += 0.45 * (value - low1);
            low2 += 0.45 * (low1 - low2);
            sum += low2;
        }
        out[i] = static_cast<float>(sum / kOver);
    }
    detail::finish(out, seed);
    return out;
}

/// Partials under a broad resonance, with breath.
[[nodiscard]] inline std::vector<float> synthSax(std::span<const MelodyNote> notes, double sampleRate, double seconds,
                                                 std::uint32_t seed = 2) {
    NormalRandom random(seed);
    double phase = 0.0;
    double breath = 0.0;
    std::vector<float> out(static_cast<std::size_t>(seconds * sampleRate));
    for (std::size_t i = 0; i < out.size(); ++i) {
        const double time = static_cast<double>(i) / sampleRate;
        const double midi = midiAt(notes, time);
        if (midi < 0.0) {
            phase = 0.0;
            continue;
        }
        const double frequency = midiToHz(midi);
        phase += frequency / sampleRate;
        phase -= std::floor(phase);
        double sum = 0.0;
        for (int k = 1; k <= 24 && k * frequency < std::min(0.45 * sampleRate, 10000.0); ++k) {
            const double partial = k * frequency;
            const double level =
                (0.35 + std::exp(-std::pow((partial - 550.0) / 400.0, 2.0))) / (1.0 + std::pow(partial / 1100.0, 2.0));
            sum += level * std::sin(2.0 * std::numbers::pi * k * phase + 0.7 * k * k);
        }
        breath += 0.3 * (random.next() - breath);
        out[i] = static_cast<float>(detail::gate(notes, time, 0.030) * (0.3 * sum + 0.012 * breath));
    }
    detail::finish(out, seed);
    return out;
}

/// A plucked string for each note: decaying, slightly inharmonic partials, a click, damped after the note's end.
[[nodiscard]] inline std::vector<float> synthGuitar(std::span<const MelodyNote> notes, double sampleRate,
                                                    double seconds, std::uint32_t seed = 3) {
    constexpr double kStiffness = 6e-5;
    constexpr double kDampSeconds = 0.020;
    NormalRandom random(seed);
    std::vector<float> out(static_cast<std::size_t>(seconds * sampleRate));
    for (const MelodyNote& note : notes) {
        const double frequency = midiToHz(note.midi);
        const std::size_t first = static_cast<std::size_t>(note.start * sampleRate);
        const std::size_t end =
            std::min(out.size(), static_cast<std::size_t>((note.end + 5.0 * kDampSeconds) * sampleRate));
        std::array<double, 26> phases{};
        for (std::size_t i = first; i < end; ++i) {
            const double since = static_cast<double>(i - first) / sampleRate;
            const double after = since - (note.end - note.start);
            const double envelope =
                std::min(1.0, since / 0.001) * (after > 0.0 ? std::exp(-after / kDampSeconds) : 1.0);
            double sum = 0.0;
            for (int k = 1; k <= 25; ++k) {
                const double partial = k * frequency * std::sqrt((1.0 + kStiffness * k * k) / (1.0 + kStiffness));
                if (partial > 0.45 * sampleRate || partial > 9000.0) {
                    break;
                }
                double& phase = phases[static_cast<std::size_t>(k)];
                phase += partial / sampleRate;
                const double level = std::fabs(std::sin(0.18 * std::numbers::pi * k)) / std::pow(k, 1.3) *
                                     std::exp(-since * (0.8 + 0.35 * k * frequency / 200.0));
                sum += level * std::sin(2.0 * std::numbers::pi * phase);
            }
            const double click = since < 0.004 ? 0.25 * random.next() * std::exp(-since / 0.0012) : 0.0;
            out[i] += static_cast<float>(0.4 * envelope * sum + click);
        }
    }
    detail::finish(out, seed);
    return out;
}

}  // namespace muffledduck::test
