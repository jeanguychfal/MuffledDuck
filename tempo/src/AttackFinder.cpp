#include "AttackFinder.hpp"

#include "PaddedSound.hpp"

#include <algorithm>
#include <cmath>
#include <numeric>

namespace muffledduck::tempo {
namespace {

constexpr double kBlockSeconds = 0.0015;
constexpr double kTenthSeconds = 0.1;
constexpr double kAboveBlocks = 5.0;
constexpr double kAboveTenths = 0.02;
constexpr double kFloor = 1e-10;

}  // namespace

AttackFinder::AttackFinder(core::ISampleSource& sound, std::uint32_t sampleRate)
    : m_sound(sound),
      m_blockSize(roundToFrames(kBlockSeconds * sampleRate)),
      m_blocksPerTenth(roundToFrames(kTenthSeconds * sampleRate / static_cast<double>(m_blockSize))) {}

void AttackFinder::from(std::int64_t frame) {
    frame = std::max<std::int64_t>(0, frame);
    const std::int64_t tenthSize = m_blockSize * m_blocksPerTenth;
    const std::int64_t scanned = m_nextTenth * tenthSize;
    if (frame < m_firstKept || frame > scanned + static_cast<std::int64_t>(kTenthsBefore) * tenthSize) {
        restart(frame);
        return;
    }
    const std::int64_t kept = std::max(m_firstKept, frame - 10 * tenthSize);
    m_attacks.erase(m_attacks.begin(), std::lower_bound(m_attacks.begin(), m_attacks.end(), kept));
    m_firstKept = kept;
}

bool AttackFinder::anyIn(std::int64_t first, std::int64_t last) {
    scanTo(last);
    const std::vector<std::int64_t>::const_iterator found =
        std::lower_bound(m_attacks.cbegin(), m_attacks.cend(), first);
    return found != m_attacks.cend() && *found <= last;
}

std::optional<std::int64_t> AttackFinder::firstAfter(std::int64_t frame, std::int64_t last) {
    const std::int64_t frames = static_cast<std::int64_t>(m_sound.numFrames());
    while (true) {
        const std::vector<std::int64_t>::const_iterator found =
            std::upper_bound(m_attacks.cbegin(), m_attacks.cend(), frame);
        if (found != m_attacks.cend()) {
            return *found <= last ? std::optional<std::int64_t>(*found) : std::nullopt;
        }
        const std::int64_t scanned = m_nextTenth * m_blockSize * m_blocksPerTenth;
        if (scanned > last || scanned >= frames) {
            return std::nullopt;
        }
        scanTenth();
    }
}

/// Starts 2 s before the tenth of `frame`: by then the means are those of a search from the start of the sound.
void AttackFinder::restart(std::int64_t frame) {
    const std::int64_t tenthSize = m_blockSize * m_blocksPerTenth;
    const std::int64_t wanted = frame / tenthSize;
    m_attacks.clear();
    m_blocks.fill(0.0);
    m_tenths.fill(0.0);
    m_nextTenth = std::max<std::int64_t>(0, wanted - static_cast<std::int64_t>(kTenthsBefore));
    m_firstKept = wanted * tenthSize;  // The attacks of the 2 s before are not kept.
    while (m_nextTenth < wanted) {
        scanTenth();
    }
}

void AttackFinder::scanTo(std::int64_t frame) {
    const std::int64_t frames = static_cast<std::int64_t>(m_sound.numFrames());
    const std::int64_t tenthSize = m_blockSize * m_blocksPerTenth;
    while (m_nextTenth * tenthSize <= frame && m_nextTenth * tenthSize < frames) {
        scanTenth();
    }
}

void AttackFinder::scanTenth() {
    const std::int64_t tenthSize = m_blockSize * m_blocksPerTenth;
    const std::int64_t first = m_nextTenth * tenthSize;
    m_block.resize(static_cast<std::size_t>(tenthSize + 1));
    readPadded(m_sound, first - 1, m_block);  // Nothing below changes if this throws.

    const std::size_t tenths = static_cast<std::size_t>(m_nextTenth);
    const double before = std::accumulate(m_tenths.begin(), m_tenths.end(), 0.0) /
                          static_cast<double>(static_cast<std::int64_t>(kTenthsBefore) * m_blocksPerTenth);
    const std::int64_t frames = static_cast<std::int64_t>(m_sound.numFrames());
    double sum = 0.0;
    for (std::int64_t k = 0; k < m_blocksPerTenth && first + k * m_blockSize < frames; ++k) {
        const float* x = m_block.data() + k * m_blockSize + 1;
        double energy = 0.0;
        for (std::int64_t n = 0; n < m_blockSize; ++n) {
            const double difference = static_cast<double>(x[n]) - static_cast<double>(x[n - 1]);
            energy += difference * difference;
        }
        energy /= static_cast<double>(m_blockSize);
        const double recent = std::accumulate(m_blocks.begin(), m_blocks.end(), 0.0) / kBlocksBefore;
        if (energy > kAboveBlocks * recent + kAboveTenths * before + kFloor && first + k * m_blockSize >= m_firstKept) {
            m_attacks.push_back(first + k * m_blockSize);
        }
        const std::int64_t number = m_nextTenth * m_blocksPerTenth + k;
        m_blocks[static_cast<std::size_t>(number) % kBlocksBefore] = energy;
        sum += energy;
    }
    m_tenths[tenths % kTenthsBefore] = sum;
    ++m_nextTenth;
}

}  // namespace muffledduck::tempo
