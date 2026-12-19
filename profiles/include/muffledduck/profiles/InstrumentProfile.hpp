#pragma once

#include "muffledduck/dsp/YinPitchDetector.hpp"

#include <array>
#include <cstddef>
#include <optional>
#include <string_view>

namespace muffledduck::profiles {

enum class InstrumentId { Guitar = 0, TenorSax = 1, Piano = 2 };

inline constexpr std::array<InstrumentId, 3> kAllInstruments{InstrumentId::Guitar, InstrumentId::TenorSax,
                                                             InstrumentId::Piano};

/// Everything that depends on the instrument: what to listen for and how to show it.
/// All frequencies are concert pitch (what sounds), with A4 = 440 Hz.
struct InstrumentProfile {
    InstrumentId id;
    std::string_view key;          ///< Stable id for settings files: "guitar", "tenor-sax", "piano".
    std::string_view displayName;
    double lowestHz;               ///< Lowest note of the instrument's range.
    double highestHz;              ///< Highest note usually played.
    double minDetectHz;            ///< Pitch search range (a margin around the playing range).
    double maxDetectHz;
    std::size_t windowSizeAt48k;   ///< Analysis window at 48 kHz: longer = lower notes, more delay.
    /// Written pitch = concert pitch + this many semitones. A tenor sax in B-flat sounds a major
    /// ninth (14 semitones) below what is written.
    int transpositionSemitones;
    bool showsGuitarStrings;       ///< Show the nearest open string (E A D G B E).
    /// False for piano: pianos are stretch-tuned, so "cents off equal temperament" is not advice.
    bool givesTuningAdvice;
};

[[nodiscard]] const InstrumentProfile& profileFor(InstrumentId id) noexcept;
[[nodiscard]] std::optional<InstrumentId> instrumentFromKey(std::string_view key) noexcept;

/// Analysis window for this profile at the given sample rate: the 48 kHz size scaled to the rate,
/// rounded up to a power of two, and long enough for minDetectHz.
[[nodiscard]] std::size_t windowSizeFor(const InstrumentProfile& profile, double sampleRate) noexcept;
[[nodiscard]] dsp::YinSettings yinSettingsFor(const InstrumentProfile& profile, double sampleRate) noexcept;

[[nodiscard]] constexpr int writtenMidi(const InstrumentProfile& profile, int concertMidi) noexcept {
    return concertMidi + profile.transpositionSemitones;
}
[[nodiscard]] constexpr int concertMidi(const InstrumentProfile& profile, int writtenMidi) noexcept {
    return writtenMidi - profile.transpositionSemitones;
}

/// Standard guitar tuning, low to high: E2 A2 D3 G3 B3 E4 (MIDI numbers).
inline constexpr std::array<int, 6> kGuitarStandardTuning{40, 45, 50, 55, 59, 64};

struct GuitarStringMatch {
    int stringNumber = 0;  ///< Guitarist's numbering: 6 = low E ... 1 = high E.
    int midi = 0;          ///< The open string's note.
    double cents = 0.0;    ///< How far the frequency is from that string's target (+ = sharp).
};

/// The open string nearest to the frequency (in cents), with the given A4.
[[nodiscard]] GuitarStringMatch nearestGuitarString(double frequencyHz, double a4Hz) noexcept;

/// A note further than this from every open string is a fretted note, not a string being tuned:
/// the string hint is not shown then.
inline constexpr double kGuitarStringRangeCents = 100.0;
[[nodiscard]] inline bool isTuningString(const GuitarStringMatch& match) noexcept {
    return match.cents >= -kGuitarStringRangeCents && match.cents <= kGuitarStringRangeCents;
}

/// Range of the A4 setting, in Hz.
inline constexpr double kMinA4Hz = 430.0;
inline constexpr double kMaxA4Hz = 450.0;
[[nodiscard]] double clampA4(double a4Hz) noexcept;

}  // namespace muffledduck::profiles
