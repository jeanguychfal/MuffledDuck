#include "muffledduck/core/AudioBuffer.hpp"

#include <gtest/gtest.h>

using muffledduck::core::AudioBuffer;
using muffledduck::core::AudioBufferView;

TEST(AudioBuffer, StartsSilentWithRequestedShape) {
    AudioBuffer buffer(2, 64);
    EXPECT_EQ(buffer.numChannels(), 2u);
    EXPECT_EQ(buffer.numFrames(), 64u);
    for (const float s : buffer.channel(1)) {
        EXPECT_EQ(s, 0.0f);
    }
}

TEST(AudioBuffer, PartialViewCoversFirstFrames) {
    AudioBuffer buffer(1, 64);
    buffer.channel(0)[3] = 1.0f;
    AudioBufferView view = buffer.view(10);
    EXPECT_EQ(view.numFrames(), 10u);
    EXPECT_EQ(view.channel(0)[3], 1.0f);
}

TEST(AudioBuffer, ClearZeroesSamples) {
    AudioBuffer buffer(2, 8);
    buffer.channel(1)[7] = 0.5f;
    buffer.clear();
    EXPECT_EQ(buffer.channel(1)[7], 0.0f);
}
