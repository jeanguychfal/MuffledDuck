#pragma once

#include <string>
#include <string_view>

namespace muffledduck::dsp {

/// Equal temperament helpers. MIDI numbering: A4 = 69, middle C (C4) = 60.
/// 100 cents = 1 semitone, 1200 cents = 1 octave.

inline constexpr int kA4Midi = 69;
inline constexpr double kDefaultA4Hz = 440.0;

/// Fractional MIDI number of a frequency: 69 + 12 log2(f / a4).
[[nodiscard]] double midiFromFrequency(double frequencyHz, double a4Hz = kDefaultA4Hz) noexcept;
[[nodiscard]] double frequencyFromMidi(double midi, double a4Hz = kDefaultA4Hz) noexcept;
/// 1200 log2(f / reference).
[[nodiscard]] double centsBetween(double frequencyHz, double referenceHz) noexcept;

struct NotePosition {
    int midi = 0;
    /// Distance from the note's centre, in [-50, +50] cents. Positive = sharp.
    double cents = 0.0;
};

/// The nearest equal-tempered note and how far the frequency is from it.
[[nodiscard]] NotePosition nearestNote(double frequencyHz, double a4Hz = kDefaultA4Hz) noexcept;

/// "C", "C#", ..., "B" (ASCII sharps).
[[nodiscard]] std::string_view pitchClassName(int midi) noexcept;
/// Scientific octave number: C4 = 60 is octave 4, B3 = 59 is octave 3.
[[nodiscard]] int octaveOf(int midi) noexcept;
/// "A4", "C#3", ...
[[nodiscard]] std::string noteName(int midi);

}  // namespace muffledduck::dsp
