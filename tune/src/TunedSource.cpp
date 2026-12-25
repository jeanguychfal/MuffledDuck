#include "muffledduck/tune/TunedSource.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <numbers>
#include <numeric>
#include <stdexcept>
#include <utility>

namespace muffledduck::tune {
namespace {

constexpr float kMaxSemitones = 12.0f;
constexpr double kRampSeconds = 0.030;  ///< On each side of the start of a joined note, without flattening.
constexpr double kSamePlace = 1e-6;     ///< A shift below it is none: the arithmetic of the grains.
constexpr double kFadeStart = 0.3;      ///< Of the way from a grain to the next, kept whole.

// A windowed sinc of kNumPoints frames around a fraction of a frame.
constexpr std::size_t kNumPoints = 16;
constexpr std::size_t kNumSums = 8;
constexpr std::size_t kPointsBefore = kNumPoints / 2;  // before the frame at or before the place
constexpr std::size_t kNumFractions = 256;
constexpr double kKaiserBeta = 7.0;

/// The modified Bessel function of the first kind, order 0. Not every standard library has std::cyl_bessel_i.
[[nodiscard]] double besselI0(double x) {
    double sum = 1.0;
    double term = 1.0;
    for (int k = 1; term > sum * 1e-17; ++k) {
        const double factor = x / (2.0 * k);
        term *= factor * factor;
        sum += term;
    }
    return sum;
}

[[nodiscard]] double sinc(double x) {
    if (x == 0.0) {
        return 1.0;
    }
    return std::sin(std::numbers::pi * x) / (std::numbers::pi * x);
}

/// One row of kNumPoints for each fraction i / kNumFractions, i < kNumFractions, each divided by its sum.
[[nodiscard]] std::vector<float> makeKernel() {
    std::vector<float> kernel(kNumFractions * kNumPoints);
    for (std::size_t row = 0; row < kNumFractions; ++row) {
        const double fraction = static_cast<double>(row) / static_cast<double>(kNumFractions);
        std::array<double, kNumPoints> weights{};
        for (std::size_t i = 0; i < kNumPoints; ++i) {
            const double distance = static_cast<double>(i) - static_cast<double>(kPointsBefore) + fraction;
            const double relative = distance / (kNumPoints / 2.0);
            // The constant factor of the window goes with the division by the sum.
            weights[i] = std::fabs(relative) < 1.0
                             ? sinc(distance) * besselI0(kKaiserBeta * std::sqrt(1.0 - relative * relative))
                             : 0.0;
        }
        const double sum = std::accumulate(weights.begin(), weights.end(), 0.0);
        for (std::size_t i = 0; i < kNumPoints; ++i) {
            kernel[row * kNumPoints + i] = static_cast<float>(weights[i] / sum);
        }
    }
    return kernel;
}

void check(const core::ISampleSource* sound, const PitchMap& map, std::span<const NoteMove> moves) {
    if (sound == nullptr) {
        throw std::invalid_argument("TunedSource: no sound");
    }
    if (map.numFrames != sound->numFrames()) {
        throw std::invalid_argument("TunedSource: a map of another length");
    }
    if (moves.size() != map.notes.size()) {
        throw std::invalid_argument("TunedSource: not one move for each note");
    }
    if (map.pitches.size() != map.marks.size()) {
        throw std::invalid_argument("TunedSource: not one pitch for each mark");
    }
    double before = -1.0;
    for (const double mark : map.marks) {
        // Written so that a mark that is not a number fails.
        if (!(mark > before && mark >= 0.0 && mark < static_cast<double>(map.numFrames))) {
            throw std::invalid_argument("TunedSource: marks that do not increase or are outside the sound");
        }
        before = mark;
    }
    std::size_t next = 0;
    for (const Note& note : map.notes) {
        if (note.firstMark != next || note.endMark <= note.firstMark || note.endMark > map.marks.size()) {
            throw std::invalid_argument("TunedSource: notes that leave a mark out");
        }
        next = note.endMark;
    }
    if (next != map.marks.size()) {
        throw std::invalid_argument("TunedSource: notes that leave a mark out");
    }
    for (const NoteMove& move : moves) {
        if (!(std::fabs(move.semitones) <= kMaxSemitones && move.flatten >= 0.0f && move.flatten <= 1.0f)) {
            throw std::invalid_argument("TunedSource: a move or a flatten out of range");
        }
    }
}

/// What a note does to a mark of pitch `midi`, in semitones.
[[nodiscard]] double shiftOf(const Note& note, const NoteMove& move, double midi) {
    return static_cast<double>(move.semitones) + static_cast<double>(move.flatten) * (note.midi - midi);
}

}  // namespace

TunedSource::TunedSource(std::unique_ptr<core::ISampleSource> sound, const PitchMap& map,
                         std::span<const NoteMove> moves)
    : m_sound(std::move(sound)) {
    check(m_sound.get(), map, moves);
    m_kernel = makeKernel();
    for (std::size_t first = 0; first < map.notes.size();) {
        std::size_t end = first + 1;
        while (end < map.notes.size() && map.notes[end].joined) {
            ++end;
        }
        planPhrase(map, moves, first, end);
        first = end;
    }
}

void TunedSource::planPhrase(const PitchMap& map, std::span<const NoteMove> moves, std::size_t firstNote,
                             std::size_t endNote) {
    const bool moved = std::any_of(moves.begin() + static_cast<std::ptrdiff_t>(firstNote),
                                   moves.begin() + static_cast<std::ptrdiff_t>(endNote), [](const NoteMove& move) {
                                       return move.semitones != 0.0f || move.flatten != 0.0f;
                                   });
    const std::size_t firstMark = map.notes[firstNote].firstMark;
    const std::size_t count = map.notes[endNote - 1].endMark - firstMark;
    if (!moved || count < 2) {
        return;
    }
    const std::span<const double> marks = std::span<const double>(map.marks).subspan(firstMark, count);
    const std::span<const float> pitches = std::span<const float>(map.pitches).subspan(firstMark, count);

    std::vector<double> shifts(count);  // semitones
    std::vector<double> flats(count);
    for (std::size_t n = firstNote; n < endNote; ++n) {
        for (std::size_t i = map.notes[n].firstMark; i < map.notes[n].endMark; ++i) {
            shifts[i - firstMark] = shiftOf(map.notes[n], moves[n], map.pitches[i]);
            flats[i - firstMark] = moves[n].flatten;
        }
    }
    // Between two joined notes, from the shift of one to that of the other.
    for (std::size_t n = firstNote + 1; n < endNote; ++n) {
        const Note& before = map.notes[n - 1];
        const Note& after = map.notes[n];
        const double start = map.marks[after.firstMark];
        const double kept = 1.0 - (static_cast<double>(moves[n - 1].flatten) + moves[n].flatten) / 2.0;
        const double half = std::min({kRampSeconds * map.sampleRate * kept, (start - map.marks[before.firstMark]) / 3.0,
                                      (map.marks[after.endMark - 1] - start) / 3.0});
        if (half < 1.0) {
            continue;
        }
        for (std::size_t i = before.firstMark; i < after.endMark; ++i) {
            const double place = (map.marks[i] - start) / half;
            if (std::fabs(place) < 1.0) {
                const double weight = 0.5 + 0.5 * std::sin(std::numbers::pi / 2.0 * place);
                shifts[i - firstMark] = (1.0 - weight) * shiftOf(before, moves[n - 1], map.pitches[i]) +
                                        weight * shiftOf(after, moves[n], map.pitches[i]);
            }
        }
    }

    // No period of a real map comes near these limits. They end the loop, whatever the map holds.
    const double longest = std::max(1.0, static_cast<double>(map.sampleRate));
    double at = marks.front();
    std::size_t j = 0;
    m_grains.push_back({at, 0.0, false});
    for (std::size_t i = 0; i + 1 < count; ++i) {
        m_longestPeriod = std::max(m_longestPeriod, marks[i + 1] - marks[i]);
    }
    while (true) {
        const double own = j + 1 < count ? marks[j + 1] - marks[j] : marks[j] - marks[j - 1];
        const double smooth = map.sampleRate / (440.0 * std::pow(2.0, (pitches[j] - 69.0) / 12.0));
        const double wanted = ((1.0 - flats[j]) * own + flats[j] * smooth) * std::pow(2.0, -shifts[j] / 12.0);
        const double period = std::min(std::max(1.0, wanted), longest);
        m_longestPeriod = std::max(m_longestPeriod, period);
        at += period;
        if (at > marks.back() - period / 2.0) {
            break;
        }
        while (j + 1 < count && std::fabs(marks[j + 1] - at) <= std::fabs(marks[j] - at)) {
            ++j;
        }
        const double shift = at - marks[j];
        m_grains.push_back({at, std::fabs(shift) < kSamePlace ? 0.0 : shift, false});
    }
    m_grains.push_back({marks.back(), 0.0, true});
}

std::uint64_t TunedSource::numFrames() const noexcept { return m_sound->numFrames(); }

void TunedSource::shifted(std::int64_t start, double shift, std::int64_t inputStart,
                          std::span<float> out) const noexcept {
    // The place wanted is `whole` + `fraction` frames before the frame: the same for the whole stretch.
    double whole = std::floor(shift);
    std::size_t row = static_cast<std::size_t>(std::lround((shift - whole) * kNumFractions));
    if (row == kNumFractions) {
        row = 0;
        whole += 1.0;
    }
    const float* input = m_input.data() + (start - static_cast<std::int64_t>(whole) -
                                           static_cast<std::int64_t>(kPointsBefore) - inputStart);
    const float* weights = m_kernel.data() + row * kNumPoints;
    for (std::size_t n = 0; n < out.size(); ++n) {
        // Separate sums: without them compilers do not use vector instructions.
        std::array<float, kNumSums> sums{};
        for (std::size_t i = 0; i < kNumPoints; i += kNumSums) {
            for (std::size_t lane = 0; lane < kNumSums; ++lane) {
                sums[lane] += input[n + i + lane] * weights[i + lane];
            }
        }
        out[n] = std::accumulate(sums.begin(), sums.end(), 0.0f);
    }
}

void TunedSource::read(std::uint64_t first, std::span<float> out) {
    if (out.empty()) {
        return;
    }
    if (m_grains.empty()) {
        m_sound->read(first, out);
        return;
    }
    // The recording from `margin` frames before what is asked to as many after it, silent outside the sound.
    const std::int64_t margin = 3 * static_cast<std::int64_t>(std::ceil(m_longestPeriod)) + 32;
    const std::int64_t begin = static_cast<std::int64_t>(first);
    const std::int64_t end = begin + static_cast<std::int64_t>(out.size());
    const std::int64_t inputStart = begin - margin;
    m_input.assign(out.size() + 2 * static_cast<std::size_t>(margin), 0.0f);
    const std::int64_t readFirst = std::max<std::int64_t>(0, inputStart);
    const std::int64_t readEnd = std::min(end + margin, static_cast<std::int64_t>(m_sound->numFrames()));
    m_sound->read(static_cast<std::uint64_t>(readFirst),
                  std::span<float>(m_input).subspan(static_cast<std::size_t>(readFirst - inputStart),
                                                    static_cast<std::size_t>(readEnd - readFirst)));
    std::copy_n(m_input.begin() + static_cast<std::ptrdiff_t>(margin), out.size(), out.begin());

    const auto after = std::upper_bound(m_grains.begin(), m_grains.end(), static_cast<double>(begin),
                                        [](double place, const Grain& grain) { return place < grain.at; });
    std::size_t k = after == m_grains.begin() ? 0 : static_cast<std::size_t>(after - m_grains.begin()) - 1;
    for (; k + 1 < m_grains.size() && m_grains[k].at < static_cast<double>(end); ++k) {
        const Grain& left = m_grains[k];
        const Grain& right = m_grains[k + 1];
        if (left.last || (left.shift == 0.0 && right.shift == 0.0)) {
            continue;
        }
        // The whole stretch from one grain to the next, whatever is asked for: the same samples with any blocks.
        const std::int64_t start = static_cast<std::int64_t>(std::ceil(left.at));
        const std::size_t length = static_cast<std::size_t>(static_cast<std::int64_t>(std::ceil(right.at)) - start);
        m_left.resize(length);
        m_right.resize(length);
        shifted(start, left.shift, inputStart, m_left);
        shifted(start, right.shift, inputStart, m_right);

        // g = 0.5 + 0.5 cos(pi u), the cosine by recurrence from the first frame where u is above 0.
        const double fadeStart = left.at + kFadeStart * (right.at - left.at);
        const double step = std::numbers::pi / ((right.at - left.at) * (1.0 - kFadeStart));
        const std::int64_t fading = static_cast<std::int64_t>(std::ceil(fadeStart)) - start;
        const double twice = 2.0 * std::cos(step);
        const double x = static_cast<double>(start + fading) - fadeStart;
        double cosine = std::cos(step * x);
        double next = std::cos(step * (x + 1.0));
        for (std::size_t n = 0; n < length; ++n) {
            float g = 1.0f;
            if (static_cast<std::int64_t>(n) >= fading) {
                g = static_cast<float>(0.5 + 0.5 * cosine);
                const double following = twice * next - cosine;
                cosine = next;
                next = following;
            }
            const std::int64_t frame = start + static_cast<std::int64_t>(n);
            if (frame >= begin && frame < end) {
                out[static_cast<std::size_t>(frame - begin)] = g * m_left[n] + (1.0f - g) * m_right[n];
            }
        }
    }
}

}  // namespace muffledduck::tune
