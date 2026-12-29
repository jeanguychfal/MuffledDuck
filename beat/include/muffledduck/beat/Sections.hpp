#pragma once

#include "muffledduck/beat/Beats.hpp"
#include "muffledduck/beat/Match.hpp"

#include <cstdint>
#include <optional>
#include <span>
#include <vector>

namespace muffledduck::beat {

// Pure, any thread (ADR 0023). The sections of a track follow each other without a gap.

struct Section {
    Beats beats;                  ///< Seconds from the start of the section, at 100%. Its strongest grid is used.
    double length = 0;            ///< Seconds, at 100%.
    std::uint32_t tempo = 10000;  ///< As heard now, hundredths of a percent.
    bool kept = false;            ///< Set by hand, and the cursor is elsewhere.
};

struct MatchedSections {
    std::vector<std::uint32_t> tempos;  ///< One for each section.
    double start = 0;                   ///< Of the first one, on the time line.
    std::vector<double> apart;          ///< Of each: the largest distance of a beat from its place. 0 without beats.
};

/// The tempo of each section and the start of the first one that put the beats of the sections on those of
/// `reference` (ADR 0023, Match). `start` is where the first section is now.
/// Empty: not sure. Throws std::invalid_argument: no section, a length <= 0, a tempo outside 70 to 150%.
[[nodiscard]] std::optional<MatchedSections> matchSections(const Placed& reference, std::span<const Section> sections,
                                                           double start);

/// The beats of a reference with sections, as one grid: as heard from its start, so to be placed at 100%. A single
/// section keeps all its grids. Throws as matchSections.
[[nodiscard]] Beats asOne(std::span<const Section> sections);

}  // namespace muffledduck::beat
