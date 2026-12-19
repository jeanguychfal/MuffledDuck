#pragma once

#include <algorithm>
#include <atomic>
#include <cstddef>
#include <span>
#include <stdexcept>
#include <vector>

namespace muffledduck::engine {

/// Lock-free single-producer / single-consumer ring buffer.
///
/// One thread (the audio callback) pushes, one other thread (the analysis loop) pops. Neither ever
/// blocks or allocates after construction. Positions are free-running counters; the capacity is a
/// power of two so that "position & mask" is the index. When the buffer is full, push() writes
/// what fits and returns the count: the caller decides what an overrun means (here: dropped samples).
template <typename T>
class SpscRingBuffer {
public:
    explicit SpscRingBuffer(std::size_t capacity) {
        if (capacity < 2 || (capacity & (capacity - 1)) != 0) {
            throw std::invalid_argument("SpscRingBuffer capacity must be a power of two >= 2");
        }
        m_storage.resize(capacity);
        m_mask = capacity - 1;
    }

    [[nodiscard]] std::size_t capacity() const noexcept { return m_storage.size(); }

    /// Producer side. Returns how many items were written (less than values.size() when full).
    std::size_t push(std::span<const T> values) noexcept {
        const std::size_t write = m_write.load(std::memory_order_relaxed);
        const std::size_t read = m_read.load(std::memory_order_acquire);
        const std::size_t count = std::min(values.size(), capacity() - (write - read));
        copyIn(write, values.first(count));
        m_write.store(write + count, std::memory_order_release);
        return count;
    }

    /// Consumer side. Returns how many items were read into out (less than out.size() when empty).
    std::size_t pop(std::span<T> out) noexcept {
        const std::size_t read = m_read.load(std::memory_order_relaxed);
        const std::size_t write = m_write.load(std::memory_order_acquire);
        const std::size_t count = std::min(out.size(), write - read);
        copyOut(read, out.first(count));
        m_read.store(read + count, std::memory_order_release);
        return count;
    }

    /// Items ready to pop (exact on the consumer thread, a lower bound elsewhere).
    [[nodiscard]] std::size_t available() const noexcept {
        return m_write.load(std::memory_order_acquire) - m_read.load(std::memory_order_acquire);
    }
    /// Space left to push (exact on the producer thread, a lower bound elsewhere).
    [[nodiscard]] std::size_t freeSpace() const noexcept { return capacity() - available(); }

    /// Empties the buffer. Only while neither side is running.
    void clear() noexcept {
        m_read.store(0);
        m_write.store(0);
    }

private:
    void copyIn(std::size_t position, std::span<const T> values) noexcept {
        const std::size_t start = position & m_mask;
        const std::size_t firstPart = std::min(values.size(), capacity() - start);
        std::copy_n(values.begin(), firstPart, m_storage.begin() + static_cast<std::ptrdiff_t>(start));
        std::copy(values.begin() + static_cast<std::ptrdiff_t>(firstPart), values.end(), m_storage.begin());
    }
    void copyOut(std::size_t position, std::span<T> out) const noexcept {
        const std::size_t start = position & m_mask;
        const std::size_t firstPart = std::min(out.size(), capacity() - start);
        std::copy_n(m_storage.begin() + static_cast<std::ptrdiff_t>(start), firstPart, out.begin());
        std::copy_n(m_storage.begin(), out.size() - firstPart, out.begin() + static_cast<std::ptrdiff_t>(firstPart));
    }

    std::vector<T> m_storage;
    std::size_t m_mask = 0;
    // On separate cache lines so producer and consumer do not slow each other down.
    alignas(64) std::atomic<std::size_t> m_write{0};
    alignas(64) std::atomic<std::size_t> m_read{0};
};

}  // namespace muffledduck::engine
