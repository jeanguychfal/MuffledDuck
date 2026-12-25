#pragma once

#include "BeatPath.hpp"
#include "muffledduck/beat/Beats.hpp"

#include <optional>
#include <vector>

namespace muffledduck::beat {

// Steps 5 and 6 of ADR 0019, Beats.

/// The clear beats of a path and their line. Empty: too few clear beats. `period` (seconds), `first`, `steady` and
/// `beats` of the result are set; the strengths are not.
[[nodiscard]] std::optional<Grid> gridOf(const std::vector<PathBeat>& path);

}  // namespace muffledduck::beat
