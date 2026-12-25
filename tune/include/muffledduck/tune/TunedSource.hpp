#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/tune/PitchMap.hpp"

#include <cstdint>
#include <memory>
#include <span>
#include <vector>

namespace muffledduck::tune {

struct NoteMove {
    float semitones = 0.0f;
    float flatten = 0.0f;  ///< 0: what is inside the note is kept. 1: a flat note.
};

/// A sound with its notes moved: same length, same timbre. Any order of reading gives the same samples. One thread at
/// a time. Not real-time.
class TunedSource final : public core::ISampleSource {
public:
    /// Copies what it needs of the map. Throws std::invalid_argument: no sound; a map of another length; not one move
    /// for each note; marks that do not increase or are outside the sound; pitches.size() != marks.size(); notes that
    /// leave a mark out; a move above 12 semitones, a flatten outside 0 to 1, or not finite.
    TunedSource(std::unique_ptr<core::ISampleSource> sound, const PitchMap& map, std::span<const NoteMove> moves);

    [[nodiscard]] std::uint64_t numFrames() const noexcept override;

    /// Throws what the sound throws.
    void read(std::uint64_t first, std::span<float> out) override;

private:
    /// At this place, the recording is heard `shift` frames later.
    struct Grain {
        double at = 0.0;
        double shift = 0.0;
        bool last = false;  ///< Of its phrase: nothing goes on from it to the next grain.
    };

    /// The grains of one phrase, made of the notes [firstNote, endNote).
    void planPhrase(const PitchMap& map, std::span<const NoteMove> moves, std::size_t firstNote, std::size_t endNote);
    /// The recording `shift` frames before the frames from `start` on, out of m_input, whose first frame is
    /// `inputStart`.
    void shifted(std::int64_t start, double shift, std::int64_t inputStart, std::span<float> out) const noexcept;

    std::unique_ptr<core::ISampleSource> m_sound;
    std::vector<Grain> m_grains;
    std::vector<float> m_kernel;  ///< The interpolation points of each fraction of a frame.
    double m_longestPeriod = 0.0;
    std::vector<float> m_input;
    std::vector<float> m_left;
    std::vector<float> m_right;
};

}  // namespace muffledduck::tune
