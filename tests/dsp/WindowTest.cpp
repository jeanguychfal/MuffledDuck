#include "muffledduck/dsp/Window.hpp"

#include <gtest/gtest.h>

#include <vector>

namespace muffledduck::dsp {
namespace {

TEST(Window, HannIsZeroAtTheStartAndOneInTheMiddle) {
    const std::vector<float> window = makeWindow(WindowType::Hann, 64);
    ASSERT_EQ(window.size(), 64u);
    EXPECT_NEAR(window[0], 0.0f, 1e-7);
    EXPECT_NEAR(window[32], 1.0f, 1e-7);
    EXPECT_NEAR(window[16], 0.5f, 1e-6);
    // Periodic form: symmetric around N/2.
    for (std::size_t n = 1; n < 32; ++n) {
        EXPECT_NEAR(window[n], window[64 - n], 1e-6);
    }
}

TEST(Window, HammingEndsAt008) {
    const std::vector<float> window = makeWindow(WindowType::Hamming, 64);
    EXPECT_NEAR(window[0], 0.08f, 1e-6);
    EXPECT_NEAR(window[32], 1.0f, 1e-6);
}

TEST(Window, RectangularIsAllOnes) {
    for (const float w : makeWindow(WindowType::Rectangular, 10)) {
        EXPECT_EQ(w, 1.0f);
    }
}

TEST(Window, CoherentGainOfHannIsHalfTheLength) {
    EXPECT_NEAR(coherentGain(makeWindow(WindowType::Hann, 1024)), 512.0, 1e-3);
    EXPECT_NEAR(coherentGain(makeWindow(WindowType::Hamming, 1000)), 540.0, 1e-3);
}

TEST(Window, ApplyMultipliesSampleBySample) {
    const std::vector<float> window{0.0f, 0.5f, 1.0f};
    const std::vector<float> input{2.0f, 2.0f, -3.0f};
    std::vector<float> output(3);
    applyWindow(window, input, output);
    EXPECT_EQ(output, (std::vector<float>{0.0f, 1.0f, -3.0f}));
}

}  // namespace
}  // namespace muffledduck::dsp
