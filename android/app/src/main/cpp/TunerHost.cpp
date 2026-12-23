#include "TunerHost.hpp"

#include "OboeInputSource.hpp"

#include "muffledduck/audio/SyntheticSource.hpp"
#include "muffledduck/io/WavFile.hpp"

#include <android/log.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <memory>
#include <string>

namespace muffledduck::android {
namespace {

constexpr const char* kTag = "MuffledDuck";

long long toMsRoundedUp(double seconds) { return static_cast<long long>(std::ceil(seconds * 1000.0)); }

const char* describe(engine::TakeEnd end) {
    switch (end) {
        case engine::TakeEnd::None: return "no take";
        case engine::TakeEnd::Stopped: return "stopped";
        case engine::TakeEnd::InputChanged: return "input changed";
        case engine::TakeEnd::NoInput: return "no input";
        case engine::TakeEnd::TimeLimit: return "time limit";
        case engine::TakeEnd::WriteFailed: return "write failed";
    }
    return "unknown";
}

}  // namespace

bool TunerHost::startMicrophone() {
    std::lock_guard lock(m_mutex);
    const bool started = m_service.start(std::make_unique<OboeInputSource>());
    if (started) {
        ++m_startCount;
    }
    return started;
}

bool TunerHost::startTestTone(float frequencyHz) {
    std::lock_guard lock(m_mutex);
    const bool started =
        m_service.start(std::make_unique<audio::SyntheticSource>(dsp::SignalSpec::saxLike(frequencyHz), 48000.0));
    if (started) {
        ++m_startCount;
    }
    return started;
}

void TunerHost::setTestTone(float frequencyHz) {
    std::lock_guard lock(m_mutex);
    if (auto* synthetic = dynamic_cast<audio::SyntheticSource*>(m_service.source())) {
        synthetic->setSpec(dsp::SignalSpec::saxLike(frequencyHz));
    }
}

void TunerHost::stop() {
    std::lock_guard lock(m_mutex);
    const auto begin = std::chrono::steady_clock::now();
    m_service.stop();
    const std::chrono::duration<double, std::milli> elapsed = std::chrono::steady_clock::now() - begin;
    __android_log_print(ANDROID_LOG_INFO, kTag, "input stopped in %.0f ms", elapsed.count());
}

bool TunerHost::isRunning() {
    std::lock_guard lock(m_mutex);
    return m_service.isRunning();
}

std::string TunerHost::lastError() {
    std::lock_guard lock(m_mutex);
    return m_service.lastError();
}

void TunerHost::setInstrument(int instrument) noexcept {
    const int clamped = std::clamp(instrument, 0, static_cast<int>(profiles::kAllInstruments.size()) - 1);
    m_service.engine().setInstrument(static_cast<profiles::InstrumentId>(clamped));
}

bool TunerHost::readTuner(std::span<float> out) {
    if (out.size() < kTunerFields || !m_service.engine().pollTuner()) {
        return false;
    }
    const engine::TunerReading& r = m_service.engine().tuner();
    out[0] = r.hasPitch ? 1.0f : 0.0f;
    out[1] = r.frequencyHz;
    out[2] = static_cast<float>(r.midi);
    out[3] = static_cast<float>(r.writtenMidi);
    out[4] = r.cents;
    out[5] = r.confidence;
    out[6] = r.levelDb;
    out[7] = static_cast<float>(r.guitarString);
    out[8] = r.guitarStringCents;
    out[9] = static_cast<float>(static_cast<int>(r.instrument));
    out[10] = static_cast<float>(r.sequence % 16'000'000);  // exact in a float
    return true;
}

bool TunerHost::readSpectrum(std::span<float> out) {
    if (out.size() < kSpectrumFields || !m_service.engine().pollSpectrum()) {
        return false;
    }
    const engine::SpectrumSnapshot& s = m_service.engine().spectrum();
    out[0] = s.bandMaxHz;
    out[1] = s.fundamentalHz;
    out[2] = static_cast<float>(s.sequence % 16'000'000);
    out[3] = static_cast<float>(engine::SpectrumSnapshot::kBands);
    std::copy(s.bandsDb.begin(), s.bandsDb.end(), out.begin() + kSpectrumHeader);
    std::copy(s.harmonicLevelsDb.begin(), s.harmonicLevelsDb.end(),
              out.begin() + static_cast<std::ptrdiff_t>(kSpectrumHeader + engine::SpectrumSnapshot::kBands));
    return true;
}

bool TunerHost::startTake(const std::filesystem::path& path, double maxSeconds) {
    engine::TakeLimits limits;
    limits.maxSeconds = maxSeconds;
    const bool started = m_recorder.start(path, limits);
    __android_log_print(started ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR, kTag, "take %s",
                        started ? "started" : "could not start");
    return started;
}

TunerHost::TakeOutcome TunerHost::finishTake() {
    const engine::TakeResult result = m_recorder.finish();
    __android_log_print(ANDROID_LOG_INFO, kTag, "take ended: %s, %llu frames", describe(result.end),
                        static_cast<unsigned long long>(result.numFrames));
    if (result.numFrames == 0) {
        return TakeOutcome::NoSound;
    }
    return result.end == engine::TakeEnd::Stopped ? TakeOutcome::Saved : TakeOutcome::EndedEarly;
}

long long TunerHost::takeElapsedMs() const noexcept {
    return m_recorder.isActive() ? toMsRoundedUp(m_recorder.seconds()) : -1;
}

long long TunerHost::wavDurationMs(const std::filesystem::path& path) {
    try {
        return toMsRoundedUp(io::readWavDuration(path));
    } catch (const io::WavError& error) {
        // The message can hold the path, and so a name that the user typed: never in the log.
        std::string message = error.what();
        const std::string file = path.string();
        const std::size_t at = message.find(file);
        if (!file.empty() && at != std::string::npos) {
            message.replace(at, file.size(), "<file>");
        }
        __android_log_print(ANDROID_LOG_ERROR, kTag, "length not read: %s", message.c_str());
        return -1;
    }
}

}  // namespace muffledduck::android
