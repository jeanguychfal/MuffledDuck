#include "RepeatLayer.hpp"

#include <algorithm>
#include <cstddef>
#include <span>

namespace muffledduck::edit {

RepeatLayer::RepeatLayer(core::ISampleSource& below, FrameRange part, std::uint32_t copies, std::uint64_t every,
                         std::uint64_t fadeFrames)
    : m_below(below),
      m_part(part),
      m_copies(copies),
      m_every(every),
      m_fadeFrames(fadeFrames),
      m_numFrames(below.numFrames() + copies * every) {}

void RepeatLayer::read(std::uint64_t first, std::span<float> out) {
    readParts(first, out);
    const std::uint64_t end = first + out.size();
    // No patch reaches before the part or past the last copy.
    if (end <= m_part.first || first >= m_part.end + m_copies * m_every) {
        return;
    }
    if (!m_jointKept) {
        keepJoint();
    }
    for (std::uint32_t copy = 1; copy <= m_copies; ++copy) {
        const std::uint64_t start = m_part.first + copy * m_every;
        for (const Patch& patch : m_joint) {
            const std::uint64_t patchFirst = start - patch.lead;
            const std::uint64_t from = std::max(first, patchFirst);
            const std::uint64_t to = std::min<std::uint64_t>(end, patchFirst + patch.samples.size());
            if (from < to) {
                std::copy_n(patch.samples.begin() + static_cast<std::ptrdiff_t>(from - patchFirst), to - from,
                            out.begin() + static_cast<std::ptrdiff_t>(from - first));
            }
        }
    }
}

void RepeatLayer::readParts(std::uint64_t first, std::span<float> out) {
    const std::uint64_t end = first + out.size();
    const std::uint64_t length = m_part.end - m_part.first;
    const std::uint64_t added = m_copies * m_every;
    std::uint64_t at = first;
    while (at < end) {
        std::uint64_t next = 0;
        std::uint64_t source = 0;
        bool silent = false;
        if (at < m_part.end) {
            next = m_part.end;
            source = at;
        } else if (at >= m_part.end + added) {
            next = end;
            source = at - added;
        } else {
            const std::uint64_t inPeriod = (at - m_part.first) % m_every;
            silent = inPeriod >= length;
            next = at - inPeriod + (silent ? m_every : length);
            source = m_part.first + inPeriod;
        }
        const std::span<float> piece =
            out.subspan(static_cast<std::size_t>(at - first), static_cast<std::size_t>(std::min(next, end) - at));
        if (silent) {
            std::fill(piece.begin(), piece.end(), 0.0f);
        } else {
            m_below.read(source, piece);
        }
        at += piece.size();
    }
}

// In the three functions below, d counts frames from the start of a copy. The part goes on for `a` frames past its
// end: out(d) = below(end + gap + d) for d < a - gap. The copy begins `b` frames early: in(d) = below(first + d) for
// d >= -b. They share n = a + b - gap frames.
void RepeatLayer::keepJoint() {
    const std::int64_t h = static_cast<std::int64_t>(m_fadeFrames);
    const std::int64_t gap = static_cast<std::int64_t>(m_every - (m_part.end - m_part.first));
    const std::int64_t a = std::min<std::int64_t>(h, static_cast<std::int64_t>(m_below.numFrames() - m_part.end));
    const std::int64_t b = std::min<std::int64_t>(h, static_cast<std::int64_t>(m_part.first));
    const std::int64_t n = a + b - gap;
    const std::int64_t outEnd = a - gap;
    const double frames = static_cast<double>(h);
    const Shares shares{outEnd, -b};
    // The fade of `out` ends where `end` says; the fade of `in` starts at -b.
    const auto fades = [frames, b](std::int64_t end) {
        return [frames, b, end](std::int64_t d) {
            return Gains{(static_cast<double>(end - d) - 0.5) / frames,
                         std::min(1.0, (static_cast<double>(d + b) + 0.5) / frames)};
        };
    };
    if (m_part.first == 0) {
        // Nothing precedes the copy: it starts as the sound starts.
        const std::int64_t fadeEnd = std::min<std::int64_t>(outEnd, 0);
        keepPatch(m_joint[0], fadeEnd - h, fadeEnd, shares, fades(fadeEnd));
    } else if (n >= h) {
        const auto blend = [b, n](std::int64_t d) {
            const double w = std::clamp((static_cast<double>(d + b) + 0.5) / static_cast<double>(n), 0.0, 1.0);
            return Gains{1.0 - w, w};
        };
        keepPatch(m_joint[0], std::min(-b, -gap), std::max<std::int64_t>(outEnd, 0), shares, blend);
    } else if (n > 0) {
        keepPatch(m_joint[0], outEnd - h, h - b, shares, fades(outEnd));  // the two fades overlap, and are added
    } else {
        keepPatch(m_joint[0], outEnd - h, outEnd, shares, fades(outEnd));
        keepPatch(m_joint[1], -b, h - b, shares, fades(outEnd));
    }
    m_jointKept = true;  // only now: a read that threw is tried again
}

template <typename GainsAt>
void RepeatLayer::keepPatch(Patch& patch, std::int64_t from, std::int64_t to, const Shares& shares,
                            const GainsAt& gainsAt) {
    const std::int64_t length = static_cast<std::int64_t>(m_part.end - m_part.first);
    // end + gap = first + every
    const std::vector<float> out =
        readShare(from, to, from, std::min(to, shares.outEnd),
                  static_cast<std::int64_t>(m_part.end) + static_cast<std::int64_t>(m_every) - length);
    const std::vector<float> in =
        readShare(from, to, std::max(from, shares.inFirst), to, static_cast<std::int64_t>(m_part.first));
    patch.lead = static_cast<std::uint64_t>(-from);
    patch.samples.resize(out.size());
    for (std::size_t i = 0; i < patch.samples.size(); ++i) {
        const Gains gains = gainsAt(from + static_cast<std::int64_t>(i));
        patch.samples[i] =
            static_cast<float>(gains.out * static_cast<double>(out[i]) + gains.in * static_cast<double>(in[i]));
    }
}

std::vector<float> RepeatLayer::readShare(std::int64_t from, std::int64_t to, std::int64_t first, std::int64_t end,
                                          std::int64_t origin) {
    std::vector<float> samples(static_cast<std::size_t>(to - from), 0.0f);
    if (first < end) {
        m_below.read(static_cast<std::uint64_t>(origin + first),
                     std::span<float>(samples).subspan(static_cast<std::size_t>(first - from),
                                                       static_cast<std::size_t>(end - first)));
    }
    return samples;
}

}  // namespace muffledduck::edit
