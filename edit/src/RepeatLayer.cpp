#include "RepeatLayer.hpp"

#include <algorithm>
#include <cstddef>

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

void RepeatLayer::keepJoint() {
    const std::uint64_t gap = m_every - (m_part.end - m_part.first);
    if (gap > 0) {
        keepEdges(gap);
    } else if (m_part.first < m_fadeFrames) {
        keepFadeOfThePart(0);  // nothing to blend with: the copy starts as the sound starts
    } else {
        keepBlend();
    }
    m_jointKept = true;  // only now: a read that threw is tried again
}

void RepeatLayer::keepFadeOfThePart(std::uint64_t gap) {
    Patch& fade = m_joint[0];
    fade.lead = gap + m_fadeFrames;
    fade.samples.resize(static_cast<std::size_t>(m_fadeFrames));
    m_below.read(m_part.end - m_fadeFrames, fade.samples);
    const double frames = static_cast<double>(m_fadeFrames);
    for (std::size_t i = 0; i < fade.samples.size(); ++i) {
        const double gain = (frames - static_cast<double>(i) - 0.5) / frames;
        fade.samples[i] = static_cast<float>(static_cast<double>(fade.samples[i]) * gain);
    }
}

void RepeatLayer::keepBlend() {
    // From the end of the part and what follows it, to what precedes it and its start.
    const std::uint64_t after = std::min(m_fadeFrames, m_below.numFrames() - m_part.end);
    Patch& blend = m_joint[0];
    blend.lead = m_fadeFrames;
    blend.samples.resize(static_cast<std::size_t>(m_fadeFrames + after));
    std::vector<float> start(blend.samples.size());
    m_below.read(m_part.end - m_fadeFrames, blend.samples);
    m_below.read(m_part.first - m_fadeFrames, start);
    const double length = static_cast<double>(blend.samples.size());
    for (std::size_t i = 0; i < blend.samples.size(); ++i) {
        const double w = (static_cast<double>(i) + 0.5) / length;
        blend.samples[i] =
            static_cast<float>((1.0 - w) * static_cast<double>(blend.samples[i]) + w * static_cast<double>(start[i]));
    }
}

void RepeatLayer::keepEdges(std::uint64_t gap) {
    const std::uint64_t edge = std::min(m_fadeFrames, gap / 2);  // r
    const double frames = static_cast<double>(edge);
    if (m_below.numFrames() - m_part.end < edge) {
        keepFadeOfThePart(gap);
    } else {
        Patch& follows = m_joint[0];
        follows.lead = gap;
        follows.samples.resize(static_cast<std::size_t>(edge));
        m_below.read(m_part.end, follows.samples);
        for (std::size_t i = 0; i < follows.samples.size(); ++i) {
            const double gain = (frames - static_cast<double>(i) - 0.5) / frames;
            follows.samples[i] = static_cast<float>(static_cast<double>(follows.samples[i]) * gain);
        }
    }
    if (m_part.first >= edge) {
        Patch& precedes = m_joint[1];
        precedes.lead = edge;
        precedes.samples.resize(static_cast<std::size_t>(edge));
        m_below.read(m_part.first - edge, precedes.samples);
        for (std::size_t i = 0; i < precedes.samples.size(); ++i) {
            const double gain = (static_cast<double>(i) + 0.5) / frames;
            precedes.samples[i] = static_cast<float>(static_cast<double>(precedes.samples[i]) * gain);
        }
    }
}

}  // namespace muffledduck::edit
