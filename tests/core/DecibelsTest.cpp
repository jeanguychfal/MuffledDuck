#include "muffledduck/core/Decibels.hpp"

#include <gtest/gtest.h>

using namespace muffledduck::core;

TEST(Decibels, KnownValues) {
    EXPECT_FLOAT_EQ(dbToGain(0.0f), 1.0f);
    EXPECT_NEAR(dbToGain(-6.0206f), 0.5f, 1e-4f);
    EXPECT_NEAR(dbToGain(20.0f), 10.0f, 1e-4f);
    EXPECT_EQ(dbToGain(kMinusInfinityDb), 0.0f);
}

TEST(Decibels, RoundTrip) {
    for (const float db : {-48.0f, -12.0f, -1.0f, 0.0f, 6.0f}) {
        EXPECT_NEAR(gainToDb(dbToGain(db)), db, 1e-3f);
    }
    EXPECT_EQ(gainToDb(0.0f), kMinusInfinityDb);
}
