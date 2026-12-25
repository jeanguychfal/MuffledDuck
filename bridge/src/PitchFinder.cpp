#include "muffledduck/bridge/PitchFinder.hpp"

#include "FiniteSound.hpp"
#include "muffledduck/io/WavReader.hpp"

#include <algorithm>
#include <utility>

namespace muffledduck::bridge {

PitchFinder::PitchFinder(std::filesystem::path file, std::uint32_t sampleRate, std::uint64_t recordedFrames)
    : m_file(std::move(file)), m_sampleRate(sampleRate), m_recordedFrames(recordedFrames) {}

bool PitchFinder::step() {
    if (m_failure) {
        std::rethrow_exception(m_failure);
    }
    if (m_done) {
        return true;
    }
    try {
        if (!m_analysis) {
            open();
        }
        if (!m_analysis->step()) {
            m_permille = std::min(999, static_cast<int>(m_analysis->progress() * 1000.0f));
            return false;
        }
        m_map = m_analysis->map();
    } catch (...) {
        m_failure = std::current_exception();
        close();
        throw;
    }
    close();
    m_permille = 1000;
    m_done = true;
    return true;
}

int PitchFinder::permille() const noexcept { return m_permille; }

void PitchFinder::open() {
    std::unique_ptr<io::WavReader> reader = std::make_unique<io::WavReader>(m_file);
    if (reader->sampleRate() != m_sampleRate || reader->numFrames() != m_recordedFrames) {
        throw io::WavError("the file has changed");
    }
    m_sound = std::make_unique<FiniteSound>(std::move(reader));
    m_analysis = std::make_unique<tune::PitchAnalysis>(*m_sound, m_sampleRate);
}

void PitchFinder::close() noexcept {
    m_analysis.reset();
    m_sound.reset();  // the file may be deleted or renamed
}

}  // namespace muffledduck::bridge
