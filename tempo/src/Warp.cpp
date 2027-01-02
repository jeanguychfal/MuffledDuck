#include "Warp.hpp"

#include <algorithm>
#include <utility>

namespace muffledduck::tempo {

Warp::Warp(std::vector<Piece> pieces) : m_pieces(std::move(pieces)) {}

std::size_t Warp::pieceAt(std::int64_t frame) const noexcept {
    const std::vector<Piece>::const_iterator after =
        std::upper_bound(m_pieces.begin() + 1, m_pieces.end(), frame,
                         [](std::int64_t value, const Piece& piece) { return value < piece.heard; });
    return static_cast<std::size_t>(after - m_pieces.begin()) - 1;
}

double Warp::offset(std::int64_t shift, std::int64_t frame) const noexcept {
    const Piece& piece = m_pieces[pieceAt(frame)];
    // Whole numbers first, and one division: with one piece, the samples are those of one tempo.
    return static_cast<double>(piece.heard + shift - piece.sound) - static_cast<double>(piece.num - piece.den) *
                                                                        static_cast<double>(frame - piece.heard) /
                                                                        static_cast<double>(piece.den);
}

double Warp::slopeAt(std::int64_t frame) const noexcept {
    const Piece& piece = m_pieces[pieceAt(frame)];
    return static_cast<double>(piece.num - piece.den) / static_cast<double>(piece.den);
}

bool Warp::isAsRecorded() const noexcept {
    return std::all_of(m_pieces.begin(), m_pieces.end(), [](const Piece& piece) { return piece.num == piece.den; });
}

}  // namespace muffledduck::tempo
