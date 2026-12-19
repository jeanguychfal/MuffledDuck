#pragma once

#include <complex>
#include <cstddef>
#include <span>
#include <vector>

namespace muffledduck::dsp {

/// Radix-2, in-place, iterative (Cooley-Tukey) complex FFT.
///
/// prepare() allocates the twiddle and bit-reversal tables; forward() and inverse() do not
/// allocate and are safe to call on a real-time or analysis thread.
/// Conventions: forward X[k] = sum x[n] e^{-2 pi i k n / N}; inverse divides by N, so
/// inverse(forward(x)) == x.
class Fft {
public:
    Fft() = default;
    explicit Fft(std::size_t size) { prepare(size); }

    /// size must be a power of two, at least 2. Throws std::invalid_argument otherwise.
    void prepare(std::size_t size);

    [[nodiscard]] std::size_t size() const noexcept { return m_size; }

    /// data.size() must equal size().
    void forward(std::span<std::complex<float>> data) const noexcept;
    void inverse(std::span<std::complex<float>> data) const noexcept;

    [[nodiscard]] static bool isPowerOfTwo(std::size_t value) noexcept {
        return value >= 1 && (value & (value - 1)) == 0;
    }
    /// Smallest power of two >= value (1 for 0).
    [[nodiscard]] static std::size_t nextPowerOfTwo(std::size_t value) noexcept;

private:
    void transform(std::span<std::complex<float>> data, bool inverse) const noexcept;

    std::size_t m_size = 0;
    std::vector<std::complex<float>> m_twiddles;  ///< e^{-2 pi i k / N}, k < N/2
    std::vector<std::size_t> m_bitReversed;
};

}  // namespace muffledduck::dsp
