#include "muffledduck/core/DotProduct.hpp"

#include <gtest/gtest.h>

#include <cstddef>
#include <vector>

namespace muffledduck::core {
namespace {

// Around the 8 separate sums: none of them, a full round, and a rest after one or more rounds.
TEST(DotProduct, IsTheSumOfTheProductsForAnySize) {
    for (const std::size_t size : {0u, 1u, 7u, 8u, 9u, 23u}) {
        std::vector<float> a(size);
        std::vector<float> b(size);
        float expected = 0.0f;
        for (std::size_t i = 0; i < size; ++i) {
            a[i] = static_cast<float>(i + 1);
            b[i] = i % 2 == 0 ? 2.0f : -1.0f;
            expected += a[i] * b[i];  // small whole numbers: exact in any order
        }
        EXPECT_EQ(dotProduct(a.data(), b.data(), size), expected) << size;
    }
}

}  // namespace
}  // namespace muffledduck::core
