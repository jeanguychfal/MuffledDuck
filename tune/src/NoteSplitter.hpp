#pragma once

#include "PeriodMarks.hpp"

#include "muffledduck/tune/PitchMap.hpp"

#include <cstdint>
#include <span>
#include <vector>

namespace muffledduck::tune {

/// Adds the notes of one phrase (ADR 0013, step 5). `marks` and `pitches` are those of the whole recording, and the
/// phrase has 2 marks or more. The first note added is not `joined`, the others are.
void appendNotes(std::span<const double> marks, std::span<const float> pitches, Phrase phrase, std::uint32_t sampleRate,
                 std::vector<Note>& notes);

}  // namespace muffledduck::tune
