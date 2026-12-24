#include "muffledduck/edit/EditedSound.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <span>
#include <stdexcept>
#include <utility>
#include <vector>

using namespace muffledduck;
using edit::Edit;
using edit::EditKind;
using edit::EditSession;

namespace {

class VectorSource final : public core::ISampleSource {
public:
    explicit VectorSource(std::vector<float> samples) : m_samples(std::move(samples)) {}

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_samples.size(); }

    void read(std::uint64_t first, std::span<float> out) override {
        if (first + out.size() > m_samples.size()) {
            throw std::out_of_range("read past the end");
        }
        std::copy_n(m_samples.begin() + static_cast<std::ptrdiff_t>(first), out.size(), out.begin());
    }

private:
    std::vector<float> m_samples;
};

/// Different at every frame, and never silent for long.
std::unique_ptr<core::ISampleSource> original(double sampleRate) {
    std::vector<float> samples(static_cast<std::size_t>(sampleRate));  // 1 s
    for (std::size_t i = 0; i < samples.size(); ++i) {
        samples[i] = static_cast<float>(static_cast<std::int32_t>((i * 7919U) % 16'000U) - 8'000) / 16'384.0f;
    }
    return std::make_unique<VectorSource>(std::move(samples));
}

std::vector<float> readInBlocks(core::ISampleSource& sound, std::size_t blockFrames) {
    std::vector<float> samples(static_cast<std::size_t>(sound.numFrames()));
    for (std::size_t first = 0; first < samples.size(); first += blockFrames) {
        sound.read(first, std::span<float>(samples).subspan(first, std::min(blockFrames, samples.size() - first)));
    }
    return samples;
}

/// The same as an EditSession with `edits` applied, whatever the size of the blocks.
void expectAsSession(const std::vector<Edit>& edits) {
    for (const double rate : {44100.0, 48000.0}) {
        EditSession session(original(rate), rate);
        for (const Edit& change : edits) {
            ASSERT_TRUE(session.apply(change.kind, change.range)) << rate;
        }
        const std::vector<float> expected = readInBlocks(session.sound(), session.sound().numFrames());
        const std::unique_ptr<core::ISampleSource> sound = edit::editedSound(original(rate), rate, edits);
        ASSERT_NE(sound, nullptr);
        ASSERT_EQ(sound->numFrames(), expected.size()) << rate;
        for (const std::size_t blockFrames : {std::size_t{1}, std::size_t{77}, std::size_t{65536}}) {
            EXPECT_TRUE(readInBlocks(*sound, blockFrames) == expected) << rate << " Hz, blocks of " << blockFrames;
        }
    }
}

TEST(EditedSound, ATrimIsThatOfAnEditSession) { expectAsSession({{EditKind::Trim, {1000, 30000}}}); }

TEST(EditedSound, ACutIsThatOfAnEditSession) {
    expectAsSession({{EditKind::Cut, {10000, 20000}}});
    expectAsSession({{EditKind::Cut, {0, 20000}}});
}

TEST(EditedSound, AFadeInIsThatOfAnEditSession) { expectAsSession({{EditKind::FadeIn, {100, 20000}}}); }

TEST(EditedSound, AFadeOutIsThatOfAnEditSession) { expectAsSession({{EditKind::FadeOut, {20000, 44100}}}); }

TEST(EditedSound, TenMixedEditsAreThoseOfAnEditSession) {
    expectAsSession({{EditKind::Trim, {500, 43500}},
                     {EditKind::Cut, {10000, 13000}},
                     {EditKind::FadeIn, {0, 5000}},
                     {EditKind::FadeOut, {35000, 40000}},
                     {EditKind::Cut, {0, 3000}},
                     {EditKind::Cut, {20000, 23000}},
                     {EditKind::FadeIn, {8000, 14000}},
                     {EditKind::Trim, {100, 30000}},
                     {EditKind::FadeOut, {9000, 12500}},
                     {EditKind::Cut, {15000, 17500}}});
}

TEST(EditedSound, WithoutEditsIsTheOriginalItself) {
    std::unique_ptr<core::ISampleSource> source = original(48000.0);
    const core::ISampleSource* address = source.get();

    const std::unique_ptr<core::ISampleSource> sound = edit::editedSound(std::move(source), 48000.0, {});

    EXPECT_EQ(sound.get(), address);
}

TEST(EditedSound, ARefusedEditThrows) {
    const std::vector<std::vector<Edit>> refused = {
        {{EditKind::Cut, {0, 2399}}},                                      // shorter than 0.05 s
        {{EditKind::Trim, {0, 48000}}},                                    // of everything
        {{EditKind::Cut, {0, 48001}}},                                     // outside the sound
        {{EditKind::Trim, {0, 9600}}, {EditKind::FadeIn, {4800, 14400}}},  // outside what the first one leaves
    };
    for (const std::vector<Edit>& edits : refused) {
        EXPECT_THROW(static_cast<void>(edit::editedSound(original(48000.0), 48000.0, edits)), std::invalid_argument);
    }
}

TEST(EditedSound, NoOriginalThrows) {
    const std::vector<Edit> edits = {{EditKind::Trim, {0, 4800}}};

    EXPECT_THROW(static_cast<void>(edit::editedSound(nullptr, 48000.0, {})), std::invalid_argument);
    EXPECT_THROW(static_cast<void>(edit::editedSound(nullptr, 48000.0, edits)), std::invalid_argument);
}

}  // namespace
