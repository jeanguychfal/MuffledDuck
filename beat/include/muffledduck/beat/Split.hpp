#pragma once

#include "muffledduck/beat/Beats.hpp"

#include <cstddef>
#include <optional>
#include <span>

namespace muffledduck::beat {

// Pure, any thread. Seconds of the edited sound (ADR 0023).

/// Where the music changes its tempo once: the mark at which two lines, one through the marks up to it and one through
/// those from it on, each of three marks or more, leave at most a third of the largest distance that one line through
/// all of them does. `marks`: in order, each with its count of beats. Empty: nowhere, as with under five marks.
[[nodiscard]] std::optional<std::size_t> whereToSplit(std::span<const Beat> marks);

}  // namespace muffledduck::beat
