// The PC's side of JniPlatform.hpp: miniaudio, and a log that Kotlin collects.

#include "JniPlatform.hpp"
#include "PcShell.hpp"

#include "muffledduck/audio/MiniaudioCaptureSource.hpp"
#include "muffledduck/audio/MiniaudioOutput.hpp"
#include "muffledduck/bridge/ToneRenderer.hpp"

#include <cstddef>
#include <deque>
#include <memory>
#include <mutex>
#include <string>

namespace muffledduck::bridge::jni {
namespace {

/// Keeps the newest lines until Kotlin takes them, so that one writer owns the log file.
class PcLog final : public ILog {
public:
    static constexpr std::size_t kMaxLines = 200;

    void write(LogLevel level, const std::string& line) noexcept override {
        try {
            std::string entry = prefix(level) + line;
            std::lock_guard lock(m_mutex);
            m_lines.push_back(std::move(entry));
            if (m_lines.size() > kMaxLines) {
                m_lines.pop_front();
            }
        } catch (...) {
            // No memory for a log line: there is nowhere left to say it.
        }
    }

    std::string drain() {
        std::lock_guard lock(m_mutex);
        std::string text;
        for (const std::string& line : m_lines) {
            text += line;
            text += '\n';
        }
        m_lines.clear();
        return text;
    }

private:
    static const char* prefix(LogLevel level) noexcept {
        switch (level) {
            case LogLevel::Info: return "info: ";
            case LogLevel::Warning: return "warning: ";
            case LogLevel::Error: return "error: ";
        }
        return "error: ";
    }

    std::mutex m_mutex;
    std::deque<std::string> m_lines;
};

class PcToneOutput final : public IToneOutput {
public:
    bool start() override {
        const bool started = m_output.start();
        if (!started) {
            logFailure(log(), "no sound for the piano", m_output.lastError().c_str());
        }
        return started;
    }
    void stop() override { m_output.stop(); }
    void setGainDb(float db) noexcept override { m_renderer.setGainDb(db); }
    void setToneHz(float hz) noexcept override { m_renderer.setToneHz(hz); }
    void setToneOn(bool on) noexcept override { m_renderer.setToneOn(on); }

private:
    ToneRenderer m_renderer;
    audio::MiniaudioOutput m_output{m_renderer};
};

PcLog& pcLog() {
    static PcLog instance;
    return instance;
}

}  // namespace

ILog& log() {
    return pcLog();
}

std::unique_ptr<audio::IAudioSource> makeMicrophone() {
    return std::make_unique<audio::MiniaudioCaptureSource>();
}

std::unique_ptr<IToneOutput> makeToneOutput() {
    return std::make_unique<PcToneOutput>();
}

}  // namespace muffledduck::bridge::jni

namespace muffledduck::pc {

std::string drainLog() {
    return bridge::jni::pcLog().drain();
}

}  // namespace muffledduck::pc
