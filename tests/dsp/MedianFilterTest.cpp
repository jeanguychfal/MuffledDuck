#include "muffledduck/dsp/MedianFilter.hpp"

#include <gtest/gtest.h>

namespace muffledduck::dsp {
namespace {

TEST(MedianFilter, EmptyIsZero) {
    const MedianFilter filter(5);
    EXPECT_TRUE(filter.empty());
    EXPECT_EQ(filter.median(), 0.0f);
}

TEST(MedianFilter, IgnoresASingleOutlier) {
    MedianFilter filter(5);
    for (const float value : {440.0f, 441.0f, 880.0f, 439.0f, 440.5f}) {
        filter.push(value);
    }
    EXPECT_FLOAT_EQ(filter.median(), 440.5f);
}

TEST(MedianFilter, EvenCountAveragesTheMiddlePair) {
    MedianFilter filter(5);
    filter.push(1.0f);
    filter.push(3.0f);
    EXPECT_FLOAT_EQ(filter.median(), 2.0f);
}

TEST(MedianFilter, OldValuesAgeOut) {
    MedianFilter filter(3);
    for (const float value : {1.0f, 1.0f, 1.0f, 5.0f, 5.0f}) {
        filter.push(value);
    }
    EXPECT_EQ(filter.size(), 3u);
    EXPECT_FLOAT_EQ(filter.median(), 5.0f);
}

TEST(MedianFilter, LengthIsClamped) {
    MedianFilter filter(1000);
    for (int i = 0; i < 100; ++i) {
        filter.push(static_cast<float>(i));
    }
    EXPECT_EQ(filter.size(), MedianFilter::kMaxLength);
}

}  // namespace
}  // namespace muffledduck::dsp
