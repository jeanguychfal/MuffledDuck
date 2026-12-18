#include "muffledduck/core/LinearSmoother.hpp"

#include <gtest/gtest.h>

using muffledduck::core::LinearSmoother;

TEST(LinearSmoother, ReachesTargetExactlyAfterRamp) {
    LinearSmoother smoother;
    smoother.prepare(100.0, 0.1);  // 10 steps
    smoother.setCurrentAndTarget(0.0f);
    smoother.setTarget(1.0f);

    float previous = 0.0f;
    for (int i = 0; i < 10; ++i) {
        const float value = smoother.next();
        EXPECT_GT(value, previous);
        previous = value;
    }
    EXPECT_EQ(previous, 1.0f);
    EXPECT_FALSE(smoother.isSmoothing());
    EXPECT_EQ(smoother.next(), 1.0f);
}

TEST(LinearSmoother, SettingSameTargetDoesNotRestartRamp) {
    LinearSmoother smoother;
    smoother.prepare(100.0, 0.1);
    smoother.setCurrentAndTarget(0.5f);
    smoother.setTarget(0.5f);
    EXPECT_FALSE(smoother.isSmoothing());
}
