#pragma once

#include <array>
#include <atomic>
#include <cstdint>

namespace muffledduck::engine {

/// Hands the latest value from one writer thread to one reader thread, lock-free and wait-free.
///
/// Three slots: the writer fills its own slot then swaps it with the shared "middle" slot; the
/// reader swaps its slot with the middle one when there is something new. Neither side ever waits
/// or sees a half-written value; the reader just skips values it was too slow to see.
/// Used to publish analysis results (tuner reading, spectrum) to a UI thread.
template <typename T>
class TripleBuffer {
public:
    TripleBuffer() = default;

    // ---- writer thread ----
    /// The slot to fill. Valid until publish().
    [[nodiscard]] T& writeSlot() noexcept { return m_slots[m_writeIndex]; }
    /// Makes the written slot the latest value.
    void publish() noexcept {
        const std::uint8_t previous =
            m_middle.exchange(static_cast<std::uint8_t>(m_writeIndex | kFreshBit), std::memory_order_acq_rel);
        m_writeIndex = static_cast<std::uint8_t>(previous & kIndexMask);
    }

    // ---- reader thread ----
    /// Takes the latest published value if there is a new one. Returns true if it changed.
    bool update() noexcept {
        if ((m_middle.load(std::memory_order_relaxed) & kFreshBit) == 0) {
            return false;
        }
        const std::uint8_t previous = m_middle.exchange(m_readIndex, std::memory_order_acq_rel);
        m_readIndex = static_cast<std::uint8_t>(previous & kIndexMask);
        return true;
    }
    /// The value taken by the last update() (a default T before the first one).
    [[nodiscard]] const T& read() const noexcept { return m_slots[m_readIndex]; }

private:
    static constexpr std::uint8_t kIndexMask = 0x3;
    static constexpr std::uint8_t kFreshBit = 0x4;

    std::array<T, 3> m_slots{};
    std::uint8_t m_writeIndex = 0;            // writer only
    std::atomic<std::uint8_t> m_middle{1};    // shared
    std::uint8_t m_readIndex = 2;             // reader only
};

}  // namespace muffledduck::engine
