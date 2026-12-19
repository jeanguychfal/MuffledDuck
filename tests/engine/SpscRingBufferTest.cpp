#include "muffledduck/engine/SpscRingBuffer.hpp"

#include <gtest/gtest.h>

#include <cstdint>
#include <numeric>
#include <stdexcept>
#include <thread>
#include <vector>

namespace muffledduck::engine {
namespace {

TEST(SpscRingBuffer, PushThenPopKeepsOrder) {
    SpscRingBuffer<int> ring(8);
    const std::vector<int> in{1, 2, 3};
    EXPECT_EQ(ring.push(in), 3u);
    EXPECT_EQ(ring.available(), 3u);
    std::vector<int> out(3);
    EXPECT_EQ(ring.pop(out), 3u);
    EXPECT_EQ(out, in);
    EXPECT_EQ(ring.available(), 0u);
}

TEST(SpscRingBuffer, WrapsAround) {
    SpscRingBuffer<int> ring(8);
    std::vector<int> scratch(6);
    for (int round = 0; round < 10; ++round) {
        std::vector<int> in(6);
        std::iota(in.begin(), in.end(), round * 6);
        ASSERT_EQ(ring.push(in), 6u);
        ASSERT_EQ(ring.pop(scratch), 6u);
        EXPECT_EQ(scratch, in) << "round " << round;
    }
}

TEST(SpscRingBuffer, OverrunWritesOnlyWhatFits) {
    SpscRingBuffer<int> ring(4);
    const std::vector<int> in{1, 2, 3, 4, 5, 6};
    EXPECT_EQ(ring.push(in), 4u);
    EXPECT_EQ(ring.freeSpace(), 0u);
    EXPECT_EQ(ring.push(in), 0u);
    std::vector<int> out(6, 0);
    EXPECT_EQ(ring.pop(out), 4u);
    EXPECT_EQ(out, (std::vector<int>{1, 2, 3, 4, 0, 0}));  // the oldest four survive
}

TEST(SpscRingBuffer, UnderrunReadsOnlyWhatIsThere) {
    SpscRingBuffer<int> ring(4);
    std::vector<int> out(3, -1);
    EXPECT_EQ(ring.pop(out), 0u);
    EXPECT_EQ(out, (std::vector<int>{-1, -1, -1}));
    const std::vector<int> in{7};
    ring.push(in);
    EXPECT_EQ(ring.pop(out), 1u);
    EXPECT_EQ(out[0], 7);
}

TEST(SpscRingBuffer, CapacityMustBeAPowerOfTwo) {
    EXPECT_THROW(SpscRingBuffer<float>(100), std::invalid_argument);
    EXPECT_NO_THROW(SpscRingBuffer<float>(128));
}

TEST(SpscRingBuffer, TwoThreadStressKeepsEverySampleInOrder) {
    constexpr std::uint32_t kTotal = 2'000'000;
    SpscRingBuffer<std::uint32_t> ring(1024);

    std::thread producer([&ring] {
        std::vector<std::uint32_t> block(97);  // odd size: exercises every wrap position
        std::uint32_t next = 0;
        while (next < kTotal) {
            const std::size_t count = std::min<std::size_t>(block.size(), kTotal - next);
            for (std::size_t i = 0; i < count; ++i) {
                block[i] = next + static_cast<std::uint32_t>(i);
            }
            std::size_t pushed = 0;
            while (pushed < count) {
                pushed += ring.push(std::span<const std::uint32_t>(block).subspan(pushed, count - pushed));
            }
            next += static_cast<std::uint32_t>(count);
        }
    });

    std::vector<std::uint32_t> out(61);
    std::uint32_t expected = 0;
    bool inOrder = true;
    while (expected < kTotal) {
        const std::size_t count = ring.pop(out);
        for (std::size_t i = 0; i < count; ++i) {
            inOrder = inOrder && out[i] == expected;
            ++expected;
        }
    }
    producer.join();
    EXPECT_TRUE(inOrder);
    EXPECT_EQ(expected, kTotal);
}

}  // namespace
}  // namespace muffledduck::engine
