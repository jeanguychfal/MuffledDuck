#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <cstdint>
#include <memory>
#include <span>
#include <vector>

namespace muffledduck::tempo {

inline constexpr std::uint32_t kSameTempo = 10000;  ///< Hundredths of a percent.
inline constexpr std::uint32_t kSlowest = 7000;
inline constexpr std::uint32_t kFastest = 15000;

/// From the frame `at` of the result on, the result at n is the sound at n + shift. `match`: how alike the two sides
/// are, 0 to 1.
struct Splice {
    std::uint64_t at = 0;
    std::int64_t shift = 0;
    float match = 1.0f;
};

/// A frame of the sound and the frame of the result where it is heard. From one node to the next, evenly.
struct Node {
    std::uint64_t sound = 0;
    std::uint64_t heard = 0;
};

struct SplicePlan {
    std::vector<Splice> splices;
    std::uint64_t until = 0;  ///< Complete for the frames of the result before `until`.
};

class SpliceFinder;
class Warp;

/// A sound slower or faster, at the same pitch. Any order of reading gives the same samples. One thread at a time.
/// Not real-time: it allocates and reads the sound.
class TempoSource final : public core::ISampleSource {
public:
    /// `known`: a plan of the same sound and tempo, or part of one. Throws std::invalid_argument: no sound, a rate
    /// outside 8000 to 192000, a tempo outside the limits, a plan whose splices do not increase or lead more than 14 ms
    /// of the recording from the ideal place or beyond the result, or with a match that is not 0 to 1.
    TempoSource(std::unique_ptr<core::ISampleSource> sound, std::uint32_t sampleRate, std::uint32_t tempo,
                SplicePlan known = {});
    /// A tempo that varies (ADR 0022). `nodes`: from {0, 0} to {frames of the sound, frames of the result}, both
    /// increasing. `known`: a plan of the same sound and nodes, or part of one. Two nodes whose length is that of a
    /// tempo in hundredths of a percent are read as that tempo, and give its samples; where a sound is so short that
    /// several tempos have that length (under 15000 frames), as the nearest one. A node is a whole frame: each pair may
    /// be one frame of the result beyond 70 or 150%, either way. But a pair of a few frames that is off by one counts
    /// as the steepest one and shortens every fade: callers give no pair that short. Throws std::invalid_argument
    /// also: nodes that do not fit the sound, a speed between two of them further outside.
    TempoSource(std::unique_ptr<core::ISampleSource> sound, std::uint32_t sampleRate, std::vector<Node> nodes,
                SplicePlan known = {});
    ~TempoSource() override;

    /// round(frames * 10000 / tempo), or where the last node is heard.
    [[nodiscard]] std::uint64_t numFrames() const noexcept override;

    /// Plans up to 5 s more. True: everything before `end` is planned. Throws what the sound throws.
    [[nodiscard]] bool plan(std::uint64_t end);

    void read(std::uint64_t first, std::span<float> out) override;  ///< Plans what is missing. Throws what the sound
                                                                    ///< throws.

    [[nodiscard]] const SplicePlan& splices() const noexcept { return m_plan; }

private:
    /// The end of both constructors: `numFrames` is set, and `warp` leads to it.
    void start(Warp warp);
    void planNextSplice();

    std::unique_ptr<core::ISampleSource> m_sound;
    std::uint32_t m_sampleRate = 0;
    std::uint64_t m_pieceFrames = 0;  ///< Of the result, that one call of plan() adds at most.
    std::uint64_t m_numFrames = 0;
    std::unique_ptr<SpliceFinder> m_finder;
    SplicePlan m_plan;
    std::vector<float> m_old;  ///< The side of a splice that is left.
    std::vector<float> m_new;  ///< The side that is joined.
};

}  // namespace muffledduck::tempo
