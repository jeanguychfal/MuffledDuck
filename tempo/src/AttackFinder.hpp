#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <array>
#include <cstdint>
#include <optional>
#include <vector>

namespace muffledduck::tempo {

/// The frames where the sound starts something: blocks of 1.5 ms from frame 0 whose energy of differences jumps above
/// that of the blocks before. Found as far as they are asked for. An attack depends only on the sound of the 2 s before
/// it, so it is the same wherever the search began.
class AttackFinder {
public:
    AttackFinder(core::ISampleSource& sound, std::uint32_t sampleRate);

    /// Makes the attacks from `frame` on available, and forgets older ones. Call before the two queries.
    void from(std::int64_t frame);

    /// Is there one in [first, last]? `first` is not before the frame given to from(). Throws what the sound throws.
    [[nodiscard]] bool anyIn(std::int64_t first, std::int64_t last);

    /// The first one after `frame` and at or before `last`. Throws what the sound throws.
    [[nodiscard]] std::optional<std::int64_t> firstAfter(std::int64_t frame, std::int64_t last);

private:
    static constexpr std::size_t kBlocksBefore = 10;
    static constexpr std::size_t kTenthsBefore = 20;

    void restart(std::int64_t frame);
    /// Scans until every attack at or before `frame` is found.
    void scanTo(std::int64_t frame);
    void scanTenth();

    core::ISampleSource& m_sound;
    std::int64_t m_blockSize = 1;
    std::int64_t m_blocksPerTenth = 1;
    std::vector<std::int64_t> m_attacks;  ///< Sorted frames.
    std::int64_t m_nextTenth = 0;         ///< The first tenth of a second not yet scanned.
    std::int64_t m_firstKept = 0;         ///< The attacks from this frame on are all in m_attacks or still to find.
    std::array<double, kBlocksBefore> m_blocks{};  ///< Of the last blocks, by their number modulo 10.
    std::array<double, kTenthsBefore> m_tenths{};  ///< Sums over the last tenths, by their number modulo 20.
    std::vector<float> m_block;
};

}  // namespace muffledduck::tempo
