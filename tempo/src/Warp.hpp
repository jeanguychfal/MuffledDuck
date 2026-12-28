#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace muffledduck::tempo {

/// The ideal place in the sound of each frame of the result: a broken line (ADR 0022). Frames in whole numbers.
class Warp {
public:
    /// From the frame `heard` of the result and `sound` of the sound on, to the next piece, the sound runs at
    /// num / den of its speed.
    struct Piece {
        std::int64_t heard = 0;
        std::int64_t sound = 0;
        std::int64_t num = 1;
        std::int64_t den = 1;
    };

    /// At least one piece, the first from frame 0, each from where the one before leads.
    explicit Warp(std::vector<Piece> pieces);

    [[nodiscard]] const std::vector<Piece>& pieces() const noexcept { return m_pieces; }
    /// The piece of the frame `frame` of the result: the last one also past the end.
    [[nodiscard]] std::size_t pieceAt(std::int64_t frame) const noexcept;
    /// (frame + shift) - ideal(frame): how far in the sound the frame `frame` of the result with `shift` is.
    [[nodiscard]] double offset(std::int64_t shift, std::int64_t frame) const noexcept;
    /// The speed at `frame`, less 1.
    [[nodiscard]] double slopeAt(std::int64_t frame) const noexcept;
    /// The result is the sound.
    [[nodiscard]] bool isAsRecorded() const noexcept;

private:
    std::vector<Piece> m_pieces;
};

}  // namespace muffledduck::tempo
