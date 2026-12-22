#include "muffledduck/engine/AnalysisEngine.hpp"

#include "muffledduck/dsp/Fft.hpp"

#include <algorithm>
#include <cmath>

namespace muffledduck::engine {
namespace {

constexpr std::size_t kSpectrumFftAt48k = 8192;

std::size_t spectrumSizeFor(double sampleRate) {
    const std::size_t scaled = static_cast<std::size_t>(std::ceil(static_cast<double>(kSpectrumFftAt48k) * sampleRate / 48000.0));
    return std::clamp<std::size_t>(dsp::Fft::nextPowerOfTwo(scaled), 1024, SpectrumSnapshot::kMaxFftSize);
}

std::size_t hopSizeFor(double sampleRate, int readingsPerSecond) {
    return std::max<std::size_t>(1, static_cast<std::size_t>(std::lround(sampleRate / readingsPerSecond)));
}

/// How long the last note stays on screen after the sound stops, whatever the reading rate.
constexpr double kHoldSeconds = 0.16;

float toDb(float rms) {
    return rms > 1e-6f ? 20.0f * std::log10(rms) : -120.0f;
}

}  // namespace

AnalysisEngine::AnalysisEngine(double sampleRate) : m_sampleRate(sampleRate) {
    prepare(sampleRate);
}

AnalysisEngine::~AnalysisEngine() {
    stopThread();
}

void AnalysisEngine::prepare(double sampleRate) {
    std::lock_guard lock(m_analysisMutex);
    m_sampleRate = sampleRate;
    m_ring.clear();
    m_received = 0;
    m_dropped = 0;
    m_hopSize = hopSizeFor(sampleRate, m_readingsPerSecond.load());

    // The history holds the longest window any profile or the spectrum needs, so changing the
    // instrument later never allocates it again.
    std::size_t longest = spectrumSizeFor(sampleRate);
    for (const profiles::InstrumentId id : profiles::kAllInstruments) {
        longest = std::max(longest, profiles::windowSizeFor(profiles::profileFor(id), sampleRate));
    }
    m_history.assign(longest, 0.0f);
    m_historyFilled = 0;
    m_drainBuffer.assign(4096, 0.0f);
    m_samplesSinceAnalysis = 0;

    m_spectrumAnalyzer.prepare(spectrumSizeFor(sampleRate), sampleRate);
    configureLocked(static_cast<profiles::InstrumentId>(m_instrument.load()));
}

void AnalysisEngine::configureLocked(profiles::InstrumentId instrument) {
    m_configuredInstrument = instrument;
    m_yin.prepare(profiles::yinSettingsFor(profiles::profileFor(instrument), m_sampleRate.load()));
    configureStabilizerLocked(m_smoothingFrames.load(), m_readingsPerSecond.load());
}

void AnalysisEngine::configureStabilizerLocked(int smoothingFrames, int readingsPerSecond) {
    m_configuredSmoothing = smoothingFrames;
    m_configuredReadingsPerSecond = readingsPerSecond;
    dsp::StabilizerSettings settings;
    settings.medianLength = static_cast<std::size_t>(smoothingFrames);
    settings.holdFrames = static_cast<std::size_t>(std::max(1L, std::lround(kHoldSeconds * readingsPerSecond)));
    m_stabilizer.configure(settings);
    m_stabilizer.setA4Hz(m_a4Hz.load());
}

void AnalysisEngine::onAudio(std::span<const float> mono) noexcept {
    const std::size_t written = m_ring.push(mono);
    const std::uint64_t before = m_received.fetch_add(mono.size(), std::memory_order_relaxed);
    if (written < mono.size()) {
        m_dropped.fetch_add(mono.size() - written, std::memory_order_relaxed);
    }
    // Wake the analysis thread only when this block completes a hop: that is exactly when
    // analyzeOnce() has something to do (both count from prepare()), so 50 wake-ups per second.
    const std::uint64_t hop = m_hopSize.load(std::memory_order_relaxed);
    if ((before + mono.size()) / hop != before / hop) {
        m_wakeups.fetch_add(1, std::memory_order_release);
        m_wakeups.notify_one();
    }
}

void AnalysisEngine::setInstrument(profiles::InstrumentId instrument) noexcept {
    m_instrument = static_cast<int>(instrument);
}

void AnalysisEngine::setA4Hz(double a4Hz) noexcept {
    m_a4Hz = profiles::clampA4(a4Hz);
}

void AnalysisEngine::setSpectrumEnabled(bool enabled) noexcept {
    m_spectrumEnabled = enabled;
}

profiles::InstrumentId AnalysisEngine::instrument() const noexcept {
    return static_cast<profiles::InstrumentId>(m_instrument.load());
}

double AnalysisEngine::a4Hz() const noexcept {
    return m_a4Hz.load();
}

void AnalysisEngine::setSmoothingFrames(int frames) noexcept {
    m_smoothingFrames = std::clamp(frames, kMinSmoothingFrames, kMaxSmoothingFrames);
}

int AnalysisEngine::smoothingFrames() const noexcept {
    return m_smoothingFrames.load();
}

void AnalysisEngine::setReadingsPerSecond(int readingsPerSecond) noexcept {
    const int clamped = std::clamp(readingsPerSecond, kMinReadingsPerSecond, kMaxReadingsPerSecond);
    m_readingsPerSecond = clamped;
    // Read by the audio thread (when to wake) and the analysis thread (when to analyze): a hop
    // that changes between the two only moves one wake-up.
    m_hopSize = hopSizeFor(m_sampleRate.load(), clamped);
}

int AnalysisEngine::readingsPerSecond() const noexcept {
    return m_readingsPerSecond.load();
}

bool AnalysisEngine::spectrumEnabled() const noexcept {
    return m_spectrumEnabled.load();
}

std::size_t AnalysisEngine::analysisWindowSize() const noexcept {
    return profiles::windowSizeFor(profiles::profileFor(instrument()), m_sampleRate.load());
}

std::size_t AnalysisEngine::spectrumFftSize() const noexcept {
    return spectrumSizeFor(m_sampleRate.load());
}

void AnalysisEngine::drainRingLocked() {
    while (true) {
        const std::size_t count = m_ring.pop(m_drainBuffer);
        if (count == 0) {
            return;
        }
        // Slide the history left and append: the newest sample is always last.
        const std::size_t size = m_history.size();
        if (count >= size) {
            std::copy_n(m_drainBuffer.begin() + static_cast<std::ptrdiff_t>(count - size), size, m_history.begin());
        } else {
            std::copy(m_history.begin() + static_cast<std::ptrdiff_t>(count), m_history.end(), m_history.begin());
            std::copy_n(m_drainBuffer.begin(), count, m_history.end() - static_cast<std::ptrdiff_t>(count));
        }
        m_historyFilled = std::min(size, m_historyFilled + count);
        m_samplesSinceAnalysis += count;
    }
}

bool AnalysisEngine::analyzeOnce() {
    std::lock_guard lock(m_analysisMutex);
    drainRingLocked();
    const std::size_t hop = m_hopSize.load(std::memory_order_relaxed);
    if (m_samplesSinceAnalysis < hop) {
        return false;
    }
    // If the thread fell behind, several hops are waiting: analyzing the newest window is enough.
    // The remainder carries over, so readings stay exactly one hop apart.
    m_samplesSinceAnalysis %= hop;
    analyzeLocked();
    return true;
}

void AnalysisEngine::analyzeLocked() {
    const profiles::InstrumentId instrumentNow = static_cast<profiles::InstrumentId>(m_instrument.load());
    if (instrumentNow != m_configuredInstrument) {
        configureLocked(instrumentNow);  // analysis thread: allocation is allowed here
    } else if (m_smoothingFrames.load() != m_configuredSmoothing ||
               m_readingsPerSecond.load() != m_configuredReadingsPerSecond) {
        configureStabilizerLocked(m_smoothingFrames.load(), m_readingsPerSecond.load());
    }
    const double a4 = m_a4Hz.load();
    m_stabilizer.setA4Hz(a4);
    const profiles::InstrumentProfile& profile = profiles::profileFor(m_configuredInstrument);
    ++m_sequence;

    const std::span<const float> history(m_history);
    const std::size_t window = m_yin.windowSize();
    dsp::PitchEstimate estimate;
    if (m_historyFilled >= window) {
        estimate = m_yin.detect(history);
    }
    const dsp::StableReading stable = m_stabilizer.update(estimate);

    TunerReading& reading = m_tuner.writeSlot();
    reading = {};
    reading.hasPitch = stable.hasPitch;
    reading.frequencyHz = static_cast<float>(stable.frequencyHz);
    reading.midi = stable.midi;
    reading.writtenMidi = profiles::writtenMidi(profile, stable.midi);
    reading.cents = static_cast<float>(stable.cents);
    reading.confidence = estimate.confidence;
    reading.levelDb = toDb(estimate.rms);
    reading.instrument = profile.id;
    reading.a4Hz = static_cast<float>(a4);
    reading.sequence = m_sequence;
    if (stable.hasPitch && profile.showsGuitarStrings) {
        const profiles::GuitarStringMatch match = profiles::nearestGuitarString(stable.frequencyHz, a4);
        if (profiles::isTuningString(match)) {
            reading.guitarString = match.stringNumber;
            reading.guitarStringCents = static_cast<float>(match.cents);
        }
    }
    m_tuner.publish();

    if (!m_spectrumEnabled.load()) {
        return;
    }
    m_spectrumAnalyzer.analyze(history);
    SpectrumSnapshot& snapshot = m_spectrum.writeSlot();
    const std::span<const float> bins = m_spectrumAnalyzer.magnitudesDb();
    snapshot.numBins = std::min(bins.size(), SpectrumSnapshot::kMaxBins);
    std::copy_n(bins.begin(), snapshot.numBins, snapshot.binsDb.begin());
    snapshot.binHz = static_cast<float>(m_spectrumAnalyzer.binHz());
    snapshot.sampleRate = static_cast<float>(m_sampleRate.load());
    snapshot.bandMaxHz = std::min(SpectrumSnapshot::kBandMaxHz, snapshot.sampleRate / 2.0f);
    m_spectrumAnalyzer.toLogBands(snapshot.bandsDb, SpectrumSnapshot::kBandMinHz, snapshot.bandMaxHz);
    snapshot.fundamentalHz = stable.hasPitch ? static_cast<float>(stable.frequencyHz) : 0.0f;
    for (std::size_t k = 0; k < SpectrumSnapshot::kMaxHarmonics; ++k) {
        snapshot.harmonicLevelsDb[k] =
            stable.hasPitch ? m_spectrumAnalyzer.levelAtDb(stable.frequencyHz * static_cast<double>(k + 1))
                            : dsp::SpectrumAnalyzer::kFloorDb;
    }
    snapshot.numPeaks = m_spectrumAnalyzer.findPeaks(snapshot.peaks, -70.0f);
    snapshot.sequence = m_sequence;
    m_spectrum.publish();
}

void AnalysisEngine::startThread() {
    if (m_threadRunning.exchange(true)) {
        return;
    }
    m_thread = std::thread([this] { runThread(); });
}

void AnalysisEngine::stopThread() {
    m_threadRunning = false;
    // Wake the thread if it is asleep waiting for audio (the source is already stopped).
    m_wakeups.fetch_add(1, std::memory_order_release);
    m_wakeups.notify_all();
    if (m_thread.joinable()) {
        m_thread.join();
    }
}

void AnalysisEngine::runThread() {
    while (true) {
        // Read the counter before looking for audio and for a stop request: a wake-up that comes in
        // afterwards changes it, so wait() returns at once instead of missing it. In the other order,
        // a whole stopThread() could fit between the two reads and the thread would sleep for good.
        const std::uint32_t seen = m_wakeups.load(std::memory_order_acquire);
        if (!m_threadRunning.load()) {
            return;
        }
        if (!analyzeOnce()) {
            m_wakeups.wait(seen, std::memory_order_acquire);
        }
    }
}

}  // namespace muffledduck::engine
