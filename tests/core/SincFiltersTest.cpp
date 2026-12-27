#include "muffledduck/core/SincFilters.hpp"

#include <gtest/gtest.h>

#include <cstddef>
#include <cstdint>
#include <numbers>
#include <numeric>
#include <vector>

namespace muffledduck::core {
namespace {

TEST(SincFilters, SincIsOneAtZeroAndZeroAtTheOtherWholeNumbers) {
    EXPECT_EQ(sinc(0.0), 1.0);
    EXPECT_NEAR(sinc(1.0), 0.0, 1e-15);
    EXPECT_NEAR(sinc(-3.0), 0.0, 1e-15);
    EXPECT_NEAR(sinc(0.5), 2.0 / std::numbers::pi, 1e-15);
}

TEST(SincFilters, BesselI0HasItsKnownValues) {
    EXPECT_EQ(besselI0(0.0), 1.0);
    EXPECT_NEAR(besselI0(1.0), 1.2660658777520084, 1e-15);
}

TEST(SincFilters, LowPassHas8TapsASideForEachSampleLeftOutIsSymmetricAndSumsTo1) {
    for (const std::uint32_t decimation : {2u, 3u, 8u}) {
        const std::vector<float> taps = makeLowPass(decimation);
        ASSERT_EQ(taps.size(), 2 * 8 * decimation + 1) << decimation;
        for (std::size_t i = 0; i < taps.size() / 2; ++i) {
            EXPECT_EQ(taps[i], taps[taps.size() - 1 - i]) << decimation << " " << i;
        }
        EXPECT_NEAR(std::accumulate(taps.begin(), taps.end(), 0.0), 1.0, 1e-6) << decimation;
    }
}

}  // namespace
}  // namespace muffledduck::core
