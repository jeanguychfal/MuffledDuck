#pragma once

#include "AttackFinder.hpp"
#include "ReducedSound.hpp"
#include "Warp.hpp"

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/tempo/TempoSource.hpp"

#include <cstdint>
#include <optional>
#include <utility>
#include <vector>

namespace muffledduck::tempo {

/// The splices of one sound along its broken line of tempo, one after the other (ADR 0018, The plan; ADR 0022, The
/// splices). The next one depends only on the sound, the line and the last one: caches apart, it keeps no state.
class SpliceFinder {
public:
    /// `sound` outlives this.
    SpliceFinder(core::ISampleSource& sound, std::uint32_t sampleRate, Warp warp, std::uint64_t numResult);

    [[nodiscard]] const Warp& warp() const noexcept { return m_warp; }

    [[nodiscard]] std::uint64_t fadeFrames() const noexcept { return static_cast<std::uint64_t>(m_fade); }
    /// From a splice to the frames that the next one can change.
    [[nodiscard]] std::uint64_t gapFrames() const noexcept { return static_cast<std::uint64_t>(m_gap); }

    /// The splice after `previous`, or the first one. Empty: the result needs none any more. Throws what the sound
    /// throws.
    [[nodiscard]] std::optional<Splice> next(const std::optional<Splice>& previous);

private:
    /// One place for a splice and one jump, in frames of the sound.
    struct Candidate {
        std::int64_t at = 0;
        std::int64_t jump = 0;  ///< Without its sign.
        std::int64_t lowest = 0;
        std::int64_t highest = 0;
        double cost = 0.0;
    };

    /// Where the next splice must be: the first frame where the error leaves its bound, `numResult` if none does.
    struct Deadline {
        std::int64_t at = 0;
        std::int64_t since = 0;  ///< Where the speed last crossed 100%.
    };

    /// Positive on the side that the next splice leaves, which is where the splice jumps to.
    [[nodiscard]] double errorAt(std::int64_t shift, std::int64_t at) const noexcept;
    /// The smallest and the largest error from `first` to `last`.
    [[nodiscard]] std::pair<double, double> errorRange(std::int64_t shift, std::int64_t first,
                                                       std::int64_t last) const noexcept;
    /// Also sets m_sign.
    [[nodiscard]] Deadline deadlineAfter(const std::optional<Splice>& previous) noexcept;
    [[nodiscard]] std::optional<Candidate> search(std::int64_t from, std::int64_t last, std::int64_t shift);
    void searchAt(std::int64_t at, std::int64_t shift, double levelMean, std::optional<Candidate>& best);
    [[nodiscard]] double attackCost(const Candidate& candidate, std::int64_t shift, double error);
    [[nodiscard]] double levelBefore(std::int64_t deadline, std::int64_t shift);
    [[nodiscard]] double windowEnergy(std::int64_t start);
    /// The jump within D frames of the candidate's whose two sides are the most alike, and how alike they are.
    [[nodiscard]] Splice refine(const Candidate& candidate, std::int64_t shift);
    [[nodiscard]] float matchOf(const float* a, const float* b) const noexcept;

    core::ISampleSource& m_sound;
    ReducedSound m_reduced;
    AttackFinder m_attacks;
    std::uint32_t m_sampleRate = 0;
    std::int64_t m_numResult = 0;
    std::int64_t m_sign = 1;  ///< +1 where the sound is faster than recorded, -1 where slower: at the next splice.
    Warp m_warp;
    double m_bound = 0.0;  ///< E, the error allowed, in frames.
    std::int64_t m_fade = 0;
    std::int64_t m_gap = 0;
    std::int64_t m_step = 0;           ///< Between two places tried: 10 ms.
    std::int64_t m_window = 0;         ///< 24 ms in reduced frames.
    std::int64_t m_fullWindow = 0;     ///< 24 ms.
    const float* m_samples = nullptr;  ///< The reduced sound of the search under way, at m_samplesFirst.
    std::int64_t m_samplesFirst = 0;
    std::vector<double> m_energies;  ///< Of the windows from m_samplesFirst on. Negative: not yet computed.
    std::vector<float> m_from;       ///< The full-rate sides of one refinement.
    std::vector<float> m_to;
};

}  // namespace muffledduck::tempo
