#include "muffledduck/dsp/NoteMath.hpp"

#include <array>
#include <cmath>

namespace muffledduck::dsp {
namespace {

constexpr std::array<std::string_view, 12> kNames{"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

int floorDiv(int value, int divisor) noexcept {
    const int quotient = value / divisor;
    return (value % divisor != 0 && value < 0) ? quotient - 1 : quotient;
}

}  // namespace

double midiFromFrequency(double frequencyHz, double a4Hz) noexcept {
    return static_cast<double>(kA4Midi) + 12.0 * std::log2(frequencyHz / a4Hz);
}

double frequencyFromMidi(double midi, double a4Hz) noexcept {
    return a4Hz * std::pow(2.0, (midi - static_cast<double>(kA4Midi)) / 12.0);
}

double centsBetween(double frequencyHz, double referenceHz) noexcept {
    return 1200.0 * std::log2(frequencyHz / referenceHz);
}

NotePosition nearestNote(double frequencyHz, double a4Hz) noexcept {
    const double exact = midiFromFrequency(frequencyHz, a4Hz);
    const double rounded = std::round(exact);
    return {static_cast<int>(rounded), (exact - rounded) * 100.0};
}

std::string_view pitchClassName(int midi) noexcept {
    const int pitchClass = midi - 12 * floorDiv(midi, 12);
    return kNames[static_cast<std::size_t>(pitchClass)];
}

int octaveOf(int midi) noexcept {
    return floorDiv(midi, 12) - 1;
}

std::string noteName(int midi) {
    return std::string(pitchClassName(midi)) + std::to_string(octaveOf(midi));
}

}  // namespace muffledduck::dsp
