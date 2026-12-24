#include "muffledduck/edit/EditSession.hpp"
#include "muffledduck/edit/Peaks.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <memory>
#include <new>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

// Counts what this test program allocates, to check that nothing grows with the length of a recording.
namespace {
constinit std::atomic<std::size_t> g_allocatedBytes{0};
void freeMemory(void* memory) noexcept { std::free(memory); }
// Called through a volatile pointer: GCC, once it inlines a delete, would take free() for a mismatch. constinit: GoogleTest
// deletes memory before the variables of this file are initialized at run time, as MSVC did with a lambda here.
constinit void (*volatile g_free)(void*) noexcept = &freeMemory;
}  // namespace

void* operator new(std::size_t size) {
    g_allocatedBytes += size;
    void* memory = std::malloc(size == 0 ? 1 : size);
    if (memory == nullptr) {
        throw std::bad_alloc();
    }
    return memory;
}

// The other scalar form is replaced too, so that every delete below frees what malloc() gave.
void* operator new(std::size_t size, const std::nothrow_t& /*tag*/) noexcept {
    g_allocatedBytes += size;
    return std::malloc(size == 0 ? 1 : size);
}

void operator delete(void* memory) noexcept { g_free(memory); }

void operator delete(void* memory, std::size_t /*size*/) noexcept { g_free(memory); }

namespace muffledduck::edit {
namespace {

/// Silence with a few loud samples, made up on each read: a long recording that takes no memory.
class SparseSource final : public core::ISampleSource {
public:
    SparseSource(std::uint64_t numFrames, std::vector<std::pair<std::uint64_t, float>> loud)
        : m_numFrames(numFrames), m_loud(std::move(loud)) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_numFrames; }

    void read(std::uint64_t first, std::span<float> out) override {
        if (first + out.size() > m_numFrames) {
            throw std::out_of_range("read past the end");
        }
        std::fill(out.begin(), out.end(), 0.0f);
        for (const auto& [frame, value] : m_loud) {
            if (frame >= first && frame < first + out.size()) {
                out[static_cast<std::size_t>(frame - first)] = value;
            }
        }
    }

private:
    std::uint64_t m_numFrames = 0;
    std::vector<std::pair<std::uint64_t, float>> m_loud;
};

class FailingSource final : public core::ISampleSource {
public:
    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return 100; }
    void read(std::uint64_t /*first*/, std::span<float> /*out*/) override { throw std::runtime_error("broken"); }
};

TEST(Peaks, AreTheLargestAbsoluteValueOfEachGroup) {
    SparseSource sound(10, {{0, 0.25f}, {1, -0.5f}, {5, 0.125f}, {9, -1.0f}});

    EXPECT_EQ(peaksOf(sound, 4), (std::vector<float>{0.5f, 0.125f, 1.0f}));
}

TEST(Peaks, OneLoudSampleIsInExactlyOnePeak) {
    const std::uint64_t length = 200000;
    for (const std::uint64_t frame : {std::uint64_t{0}, std::uint64_t{63}, std::uint64_t{64}, std::uint64_t{65535},
                                      std::uint64_t{65536}, length - 1}) {
        SparseSource sound(length, {{frame, -0.75f}});

        const std::vector<float> peaks = peaksOf(sound, 64);

        ASSERT_EQ(peaks.size(), (length + 63) / 64);
        EXPECT_EQ(peaks[static_cast<std::size_t>(frame / 64)], 0.75f) << frame;
        EXPECT_EQ(std::count(peaks.begin(), peaks.end(), 0.0f), static_cast<std::ptrdiff_t>(peaks.size() - 1));
    }
}

TEST(Peaks, AGroupMayBeLongerThanABlockOfReading) {
    SparseSource sound(250000, {{99999, 0.5f}, {100000, 0.25f}});

    EXPECT_EQ(peaksOf(sound, 100000), (std::vector<float>{0.5f, 0.25f, 0.0f}));
}

TEST(Peaks, OfNoSoundAreEmpty) {
    SparseSource sound(0, {});

    EXPECT_TRUE(peaksOf(sound, 64).empty());
}

TEST(Peaks, ThrowWhatReadThrows) {
    FailingSource sound;

    EXPECT_THROW(static_cast<void>(peaksOf(sound, 64)), std::runtime_error);
}

/// 30 minutes, at 48 kHz (86.4 million frames) and at 44.1 kHz.
class LongRecordingTest : public testing::TestWithParam<int> {};

INSTANTIATE_TEST_SUITE_P(Rates, LongRecordingTest, testing::Values(48000, 44100),
                         [](const testing::TestParamInfo<int>& rate) { return "Hz" + std::to_string(rate.param); });

TEST_P(LongRecordingTest, IsCutNearItsEndWithoutMemoryInProportionToItsLength) {
    const std::uint64_t rate = static_cast<std::uint64_t>(GetParam());
    const std::uint64_t length = 30 * 60 * rate;
    const std::uint64_t cutFirst = length - 10 * rate;
    const std::uint64_t cutEnd = cutFirst + rate;
    // Before the cut, inside it, and after it.
    EditSession session(
        std::make_unique<SparseSource>(length,
                                       std::vector<std::pair<std::uint64_t, float>>{
                                           {1000, 0.5f}, {cutFirst + rate / 2, 0.9f}, {cutEnd + 1000, 0.7f}}),
        static_cast<double>(rate));
    const std::size_t numPeaks = static_cast<std::size_t>((length - rate + 63) / 64);

    const std::size_t allocatedBefore = g_allocatedBytes;
    ASSERT_TRUE(session.apply(EditKind::Cut, {cutFirst, cutEnd}));
    const std::vector<float> peaks = peaksOf(session.sound(), 64);
    const std::size_t allocated = g_allocatedBytes - allocatedBefore;

    EXPECT_LT(allocated, numPeaks * sizeof(float) + 1024 * 1024);
    ASSERT_EQ(peaks.size(), numPeaks);
    EXPECT_EQ(peaks[1000 / 64], 0.5f);
    EXPECT_EQ(peaks[static_cast<std::size_t>((cutFirst + 1000) / 64)], 0.7f);
    EXPECT_EQ(std::count(peaks.begin(), peaks.end(), 0.0f), static_cast<std::ptrdiff_t>(numPeaks - 2));
}

}  // namespace
}  // namespace muffledduck::edit
