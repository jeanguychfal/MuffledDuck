#pragma once

#include "muffledduck/core/ISampleSource.hpp"

#include <cstdint>
#include <exception>
#include <filesystem>
#include <memory>
#include <utility>

namespace muffledduck::bridge {

/// The sound of the WAV file of a track, a sample that is no number read as silence. Throws WavError (also: the rate or
/// the length differ, so the file has changed) and std::system_error.
[[nodiscard]] std::unique_ptr<core::ISampleSource> openTrackSound(const std::filesystem::path& file,
                                                                  std::uint32_t sampleRate,
                                                                  std::uint64_t recordedFrames);

/// The steps that PitchFinder and RisesFinder take through a file, whose contract is that of PitchFinder. Analysis is
/// made of an ISampleSource and a rate, and its step() gives true once done.
template <typename Analysis>
class FileSteps {
public:
    FileSteps(std::filesystem::path file, std::uint32_t sampleRate, std::uint64_t recordedFrames)
        : m_file(std::move(file)), m_sampleRate(sampleRate), m_recordedFrames(recordedFrames) {}

    /// progress(analysis) is the permille after a step, below 1000; take(analysis) keeps the result.
    template <typename Progress, typename Take>
    [[nodiscard]] bool step(Progress progress, Take take) {
        if (m_failure) {
            std::rethrow_exception(m_failure);
        }
        if (m_done) {
            return true;
        }
        try {
            if (!m_analysis) {
                m_sound = openTrackSound(m_file, m_sampleRate, m_recordedFrames);
                m_analysis = std::make_unique<Analysis>(*m_sound, m_sampleRate);
            }
            if (!m_analysis->step()) {
                m_permille = progress(*m_analysis);
                return false;
            }
            take(*m_analysis);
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

    [[nodiscard]] int permille() const noexcept { return m_permille; }

private:
    void close() noexcept {
        m_analysis.reset();
        m_sound.reset();  // the file may be deleted or renamed
    }

    std::filesystem::path m_file;
    std::uint32_t m_sampleRate = 0;
    std::uint64_t m_recordedFrames = 0;
    std::unique_ptr<core::ISampleSource> m_sound;  ///< Null before the first step and once closed.
    std::unique_ptr<Analysis> m_analysis;          ///< Reads m_sound: after it, so that it is destroyed first.
    int m_permille = 0;
    bool m_done = false;
    std::exception_ptr m_failure;
};

}  // namespace muffledduck::bridge
