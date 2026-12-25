#include "NoteSplitter.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <limits>
#include <utility>

namespace muffledduck::tune {
namespace {

constexpr double kStepSeconds = 0.010;        ///< From one pitch read to the next.
constexpr double kCutCost = 6.0;              ///< In semitones squared.
constexpr std::size_t kMaxPieceSteps = 1000;  ///< 10 s
constexpr double kSameNote = 0.4;             ///< Semitones.
constexpr std::size_t kMinPieceSteps = 6;     ///< 60 ms
constexpr double kEndSeconds = 0.060;         ///< Left out of the pitch at both ends of a long note.
constexpr double kLongSeconds = 0.240;
constexpr double kNearMedian = 1.5;  ///< Semitones.

/// The phrase read every 10 ms. A piece is made of steps [start, end).
struct Steps {
    std::vector<std::uint32_t> marks;  ///< Of each step the last mark at or before it, then the end of the phrase.
    std::vector<double> pitches;       ///< One for each step, from the first one of the phrase.
};

[[nodiscard]] Steps readSteps(std::span<const double> marks, std::span<const float> pitches, Phrase phrase,
                              std::uint32_t sampleRate) {
    const double step = kStepSeconds * sampleRate;
    const std::size_t count =
        static_cast<std::size_t>((marks[phrase.endMark - 1] - marks[phrase.firstMark]) / step) + 1;
    Steps steps;
    steps.marks.reserve(count + 1);
    steps.pitches.reserve(count);
    std::uint32_t mark = phrase.firstMark;
    for (std::size_t k = 0; k < count; ++k) {
        const double place = marks[phrase.firstMark] + static_cast<double>(k) * step;
        while (mark + 1 < phrase.endMark && marks[mark + 1] <= place) {
            ++mark;
        }
        steps.marks.push_back(mark);
        steps.pitches.push_back(static_cast<double>(pitches[mark]) - pitches[phrase.firstMark]);
    }
    steps.marks.push_back(phrase.endMark);
    return steps;
}

/// The first step of each piece, then the number of steps: the cuts with the smallest sum, over the pieces, of the
/// squared distances from their mean plus kCutCost.
[[nodiscard]] std::vector<std::size_t> findCuts(const std::vector<double>& pitches) {
    const std::size_t count = pitches.size();
    std::vector<double> sums(count + 1, 0.0);
    std::vector<double> squares(count + 1, 0.0);
    for (std::size_t k = 0; k < count; ++k) {
        sums[k + 1] = sums[k] + pitches[k];
        squares[k + 1] = squares[k] + pitches[k] * pitches[k];
    }
    std::vector<double> cost(count + 1, std::numeric_limits<double>::infinity());
    std::vector<std::size_t> before(count + 1, 0);
    cost[0] = 0.0;
    for (std::size_t end = 1; end <= count; ++end) {
        for (std::size_t start = end > kMaxPieceSteps ? end - kMaxPieceSteps : 0; start < end; ++start) {
            const double sum = sums[end] - sums[start];
            const double value =
                cost[start] + squares[end] - squares[start] - sum * sum / static_cast<double>(end - start) + kCutCost;
            if (value < cost[end]) {
                cost[end] = value;
                before[end] = start;
            }
        }
    }
    std::vector<std::size_t> cuts{count};
    for (std::size_t end = count; end > 0; end = before[end]) {
        cuts.push_back(before[end]);
    }
    std::reverse(cuts.begin(), cuts.end());
    return cuts;
}

/// The pitch of the note made of the marks [first, end) of the phrase.
[[nodiscard]] double notePitch(std::span<const double> marks, std::span<const float> pitches, Phrase phrase,
                               std::uint32_t first, std::uint32_t end, std::uint32_t sampleRate) {
    end = std::max(end, first + 1);
    const double start = marks[first];
    const double last = marks[end - 1];
    if (last - start > kLongSeconds * sampleRate) {
        const double left = kEndSeconds * sampleRate;
        while (marks[first] - start < left) {
            ++first;
        }
        while (last - marks[end - 1] < left) {
            --end;
        }
    }
    std::vector<std::pair<double, double>> values;  // pitch, length of the period
    double total = 0.0;
    for (std::uint32_t i = first; i < end; ++i) {
        const double length = i + 1 < phrase.endMark ? marks[i + 1] - marks[i] : marks[i] - marks[i - 1];
        values.emplace_back(pitches[i], length);
        total += length;
    }
    std::sort(values.begin(), values.end());
    double median = values.back().first;
    double reached = 0.0;
    for (const auto& [pitch, length] : values) {
        reached += length;
        if (reached >= total / 2.0) {
            median = pitch;
            break;
        }
    }
    double sum = 0.0;
    double weight = 0.0;
    for (const auto& [pitch, length] : values) {
        if (std::fabs(pitch - median) <= kNearMedian) {
            sum += pitch * length;
            weight += length;
        }
    }
    return sum / weight;
}

/// Removes one cut, if two neighbours are too close in pitch or a piece is too short. False: nothing to do.
template <typename Pitch>
[[nodiscard]] bool mergeOnce(std::vector<std::size_t>& cuts, const Pitch& pitchOf) {
    for (std::size_t k = 1; k + 1 < cuts.size(); ++k) {
        if (std::fabs(pitchOf(cuts[k - 1], cuts[k]) - pitchOf(cuts[k], cuts[k + 1])) < kSameNote) {
            cuts.erase(cuts.begin() + static_cast<std::ptrdiff_t>(k));
            return true;
        }
    }
    constexpr double kNone = std::numeric_limits<double>::infinity();
    for (std::size_t k = 0; k + 1 < cuts.size() && cuts.size() > 2; ++k) {
        if (cuts[k + 1] - cuts[k] >= kMinPieceSteps) {
            continue;
        }
        const double own = pitchOf(cuts[k], cuts[k + 1]);
        const double toLeft = k > 0 ? std::fabs(own - pitchOf(cuts[k - 1], cuts[k])) : kNone;
        const double toRight = k + 2 < cuts.size() ? std::fabs(own - pitchOf(cuts[k + 1], cuts[k + 2])) : kNone;
        cuts.erase(cuts.begin() + static_cast<std::ptrdiff_t>(toLeft < toRight ? k : k + 1));
        return true;
    }
    return false;
}

}  // namespace

void appendNotes(std::span<const double> marks, std::span<const float> pitches, Phrase phrase, std::uint32_t sampleRate,
                 std::vector<Note>& notes) {
    const Steps steps = readSteps(marks, pitches, phrase, sampleRate);
    std::vector<std::size_t> cuts = findCuts(steps.pitches);
    const auto pitchOf = [&](std::size_t start, std::size_t end) {
        return notePitch(marks, pitches, phrase, steps.marks[start], steps.marks[end], sampleRate);
    };
    while (mergeOnce(cuts, pitchOf)) {
    }
    for (std::size_t k = 0; k + 1 < cuts.size(); ++k) {
        notes.push_back({steps.marks[cuts[k]], steps.marks[cuts[k + 1]], pitchOf(cuts[k], cuts[k + 1]), k > 0});
    }
}

}  // namespace muffledduck::tune
