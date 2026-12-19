#include "muffledduck/engine/TripleBuffer.hpp"

#include <gtest/gtest.h>

#include <atomic>
#include <cstdint>
#include <thread>

namespace muffledduck::engine {
namespace {

struct Pair {
    std::uint64_t a = 0;
    std::uint64_t b = 0;
};

TEST(TripleBuffer, NothingNewAtFirst) {
    TripleBuffer<int> buffer;
    EXPECT_FALSE(buffer.update());
    EXPECT_EQ(buffer.read(), 0);
}

TEST(TripleBuffer, ReaderSeesTheLatestPublishedValue) {
    TripleBuffer<int> buffer;
    buffer.writeSlot() = 1;
    buffer.publish();
    buffer.writeSlot() = 2;
    buffer.publish();
    EXPECT_TRUE(buffer.update());
    EXPECT_EQ(buffer.read(), 2);
    EXPECT_FALSE(buffer.update());  // nothing newer
    EXPECT_EQ(buffer.read(), 2);
    buffer.writeSlot() = 3;
    buffer.publish();
    EXPECT_TRUE(buffer.update());
    EXPECT_EQ(buffer.read(), 3);
}

TEST(TripleBuffer, ValuesAreNeverTornAcrossThreads) {
    TripleBuffer<Pair> buffer;
    std::atomic<bool> done{false};
    std::thread writer([&] {
        for (std::uint64_t i = 1; i <= 500'000; ++i) {
            Pair& slot = buffer.writeSlot();
            slot.a = i;
            slot.b = i * 3;
            buffer.publish();
        }
        done = true;
    });
    std::uint64_t last = 0;
    bool consistent = true;
    bool monotonic = true;
    while (!done.load() || buffer.update()) {
        if (buffer.update()) {
            const Pair& value = buffer.read();
            consistent = consistent && value.b == value.a * 3;
            monotonic = monotonic && value.a > last;
            last = value.a;
        }
    }
    writer.join();
    EXPECT_TRUE(consistent);
    EXPECT_TRUE(monotonic);
    EXPECT_EQ(buffer.read().a, 500'000u);
}

}  // namespace
}  // namespace muffledduck::engine
