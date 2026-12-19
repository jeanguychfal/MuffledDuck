#include "muffledduck/profiles/InstrumentProfile.hpp"

#include "muffledduck/dsp/Fft.hpp"
#include "muffledduck/dsp/NoteMath.hpp"

#include <algorithm>
#include <cmath>

namespace muffledduck::profiles {
namespace {

// Guitar: E2 (82 Hz) to about E6 at the 24th fret; drop-D and down-tuning still fit above 60 Hz.
// Tenor sax: concert A-flat 2 (written B-flat 3) up to concert E5, plus altissimo.
// Piano: A0 (27.5 Hz) to C8 (4186 Hz); the long window is the price of the lowest octave.
constexpr std::array<InstrumentProfile, 3> kProfiles{{
    {InstrumentId::Guitar, "guitar", "Guitar", 82.41, 1318.5, 60.0, 1500.0, 2048, 0, true, true},
    {InstrumentId::TenorSax, "tenor-sax", "Tenor sax (B\xE2\x99\xAD)", 103.83, 830.6, 90.0, 1100.0, 2048, 14, false,
     true},
    {InstrumentId::Piano, "piano", "Piano", 27.5, 4186.0, 26.0, 4400.0, 4096, 0, false, false},
}};

}  // namespace

const InstrumentProfile& profileFor(InstrumentId id) noexcept {
    return kProfiles[static_cast<std::size_t>(id)];
}

std::optional<InstrumentId> instrumentFromKey(std::string_view key) noexcept {
    for (const InstrumentProfile& profile : kProfiles) {
        if (profile.key == key) {
            return profile.id;
        }
    }
    return std::nullopt;
}

std::size_t windowSizeFor(const InstrumentProfile& profile, double sampleRate) noexcept {
    const double scaled = static_cast<double>(profile.windowSizeAt48k) * sampleRate / 48000.0;
    std::size_t size = dsp::Fft::nextPowerOfTwo(static_cast<std::size_t>(std::ceil(scaled)));
    // YIN needs the longest period (plus 2 samples) inside half the window.
    const std::size_t longestPeriod = static_cast<std::size_t>(std::ceil(sampleRate / profile.minDetectHz));
    while (longestPeriod + 2 >= size / 2) {
        size *= 2;
    }
    return std::max<std::size_t>(size, 64);
}

dsp::YinSettings yinSettingsFor(const InstrumentProfile& profile, double sampleRate) noexcept {
    dsp::YinSettings settings;
    settings.sampleRate = sampleRate;
    settings.windowSize = windowSizeFor(profile, sampleRate);
    settings.minFrequencyHz = profile.minDetectHz;
    settings.maxFrequencyHz = std::min(profile.maxDetectHz, sampleRate / 4.0);
    return settings;
}

GuitarStringMatch nearestGuitarString(double frequencyHz, double a4Hz) noexcept {
    GuitarStringMatch best;
    double bestDistance = 1e9;
    for (std::size_t i = 0; i < kGuitarStandardTuning.size(); ++i) {
        const int midi = kGuitarStandardTuning[i];
        const double cents = dsp::centsBetween(frequencyHz, dsp::frequencyFromMidi(midi, a4Hz));
        if (std::fabs(cents) < bestDistance) {
            bestDistance = std::fabs(cents);
            best = {static_cast<int>(6 - i), midi, cents};
        }
    }
    return best;
}

double clampA4(double a4Hz) noexcept {
    if (!std::isfinite(a4Hz)) {
        return dsp::kDefaultA4Hz;
    }
    return std::clamp(a4Hz, kMinA4Hz, kMaxA4Hz);
}

}  // namespace muffledduck::profiles
