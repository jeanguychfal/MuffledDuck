#pragma once

#include "muffledduck/core/ISampleSource.hpp"
#include "muffledduck/dsp/Fft.hpp"

#include <complex>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace muffledduck::beat {

inline constexpr int kRisesPerSecond = 200;

/// How much a sound gets louder, over 24 bands, kRisesPerSecond times a second (ADR 0019, Rises). Not real-time.
class Rises {
public:
    /// Throws std::invalid_argument: a rate outside 8000 to 192000. `sound` outlives this. One thread at a time.
    Rises(core::ISampleSource& sound, std::uint32_t sampleRate);

    /// Takes 5 s of sound. True: done. Throws what the sound throws.
    [[nodiscard]] bool step();

    /// Never goes back.
    [[nodiscard]] int permille() const noexcept;

    /// Value t is at t / kRisesPerSecond seconds. After step() returned true; empty before.
    [[nodiscard]] const std::vector<float>& values() const noexcept { return m_values; }

private:
    /// The first sample of the window around value `t`, before the sound when negative.
    [[nodiscard]] std::int64_t windowStart(std::size_t t) const noexcept;
    void energies(std::size_t first, std::size_t end);
    void finish();

    core::ISampleSource& m_sound;
    std::uint32_t m_sampleRate;
    std::size_t m_total = 0;  ///< Number of values.
    std::size_t m_done = 0;   ///< Values whose energies are known.
    bool m_finished = false;
    dsp::Fft m_fft;
    std::vector<float> m_window;
    std::vector<std::size_t> m_edges;  ///< First bin of each band, and the end of the last.
    std::vector<float> m_samples;      ///< Of one step.
    std::vector<std::complex<float>> m_spectrum;
    std::vector<float> m_energies;  ///< m_total * bands, until the values are made.
    std::vector<float> m_values;
};

}  // namespace muffledduck::beat
