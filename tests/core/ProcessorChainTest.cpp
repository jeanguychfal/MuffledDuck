#include "muffledduck/core/AudioBuffer.hpp"
#include "muffledduck/core/ProcessorChain.hpp"

#include <gtest/gtest.h>

#include <memory>
#include <string>
#include <vector>

using namespace muffledduck::core;

namespace {

/// Test double: records calls and adds a constant, so ordering is observable.
class RecordingProcessor final : public IAudioProcessor {
public:
    RecordingProcessor(std::string id, float offset, std::vector<std::string>& log)
        : id_(std::move(id)), offset_(offset), log_(log) {}

    void prepare(const ProcessSpec& spec) override {
        preparedRate = spec.sampleRate;
        log_.push_back(id_ + ":prepare");
    }
    void process(AudioBufferView buffer) noexcept override {
        for (std::size_t ch = 0; ch < buffer.numChannels(); ++ch) {
            for (float& s : buffer.channel(ch)) {
                s = s * 2.0f + offset_;
            }
        }
    }
    void reset() noexcept override { log_.push_back(id_ + ":reset"); }
    [[nodiscard]] std::string_view name() const noexcept override { return id_; }

    double preparedRate = 0.0;

private:
    std::string id_;
    float offset_;
    std::vector<std::string>& log_;
};

}  // namespace

TEST(ProcessorChain, PreparesEveryProcessorInOrder) {
    std::vector<std::string> log;
    ProcessorChain chain;
    auto& a = chain.add(std::make_unique<RecordingProcessor>("a", 0.0f, log));
    chain.add(std::make_unique<RecordingProcessor>("b", 0.0f, log));

    chain.prepare({44100.0, 128, 2});

    EXPECT_EQ(chain.size(), 2u);
    EXPECT_EQ(a.preparedRate, 44100.0);
    EXPECT_EQ(log, (std::vector<std::string>{"a:prepare", "b:prepare"}));
}

TEST(ProcessorChain, ProcessesInSeries) {
    std::vector<std::string> log;
    ProcessorChain chain;
    chain.add(std::make_unique<RecordingProcessor>("a", 1.0f, log));  // x*2+1
    chain.add(std::make_unique<RecordingProcessor>("b", 3.0f, log));  // x*2+3
    chain.prepare({48000.0, 4, 1});

    AudioBuffer buffer(1, 4);
    chain.process(buffer.view());

    // (0*2+1)*2+3 = 5: order matters, so this proves a runs before b.
    EXPECT_EQ(buffer.channel(0)[0], 5.0f);
}

TEST(ProcessorChain, ResetReachesEveryProcessor) {
    std::vector<std::string> log;
    ProcessorChain chain;
    chain.add(std::make_unique<RecordingProcessor>("a", 0.0f, log));
    chain.add(std::make_unique<RecordingProcessor>("b", 0.0f, log));
    chain.reset();
    EXPECT_EQ(log, (std::vector<std::string>{"a:reset", "b:reset"}));
}

TEST(ProcessorChain, EmptyChainLeavesAudioUntouched) {
    ProcessorChain chain;
    chain.prepare({48000.0, 4, 1});
    AudioBuffer buffer(1, 4);
    buffer.channel(0)[2] = 0.25f;
    chain.process(buffer.view());
    EXPECT_EQ(buffer.channel(0)[2], 0.25f);
}
