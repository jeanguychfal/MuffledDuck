#include "muffledduck/bridge/RisesFinder.hpp"

#include "FiniteSound.hpp"
#include "muffledduck/io/WavReader.hpp"

#include <utility>

namespace muffledduck::bridge {

RisesFinder::RisesFinder(std::filesystem::path file, std::uint32_t sampleRate, std::uint64_t recordedFrames)
    : m_file(std::move(file)), m_sampleRate(sampleRate), m_recordedFrames(recordedFrames) {}

bool RisesFinder::step() {
    if (m_failure) {
        std::rethrow_exception(m_failure);
    }
    if (m_done) {
        return true;
    }
    try {
        if (!m_rises) {
            open();
        }
        if (!m_rises->step()) {
            m_permille = m_rises->permille();  // below 1000 until the values are there
            return false;
        }
        m_values = m_rises->values();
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

int RisesFinder::permille() const noexcept { return m_permille; }

void RisesFinder::open() {
    std::unique_ptr<io::WavReader> reader = std::make_unique<io::WavReader>(m_file);
    if (reader->sampleRate() != m_sampleRate || reader->numFrames() != m_recordedFrames) {
        throw io::WavError("the file has changed");
    }
    m_sound = std::make_unique<FiniteSound>(std::move(reader));
    m_rises = std::make_unique<beat::Rises>(*m_sound, m_sampleRate);
}

void RisesFinder::close() noexcept {
    m_rises.reset();
    m_sound.reset();  // the file may be deleted or renamed
}

}  // namespace muffledduck::bridge
