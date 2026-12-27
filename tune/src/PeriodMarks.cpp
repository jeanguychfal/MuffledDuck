#include "PeriodMarks.hpp"

#include "muffledduck/core/DotProduct.hpp"

#include <algorithm>
#include <cmath>

namespace muffledduck::tune {
namespace {

constexpr std::size_t kMinRunFrames = 5;     ///< 50 ms
constexpr std::size_t kMaxRunFrames = 1000;  ///< 10 s
constexpr std::size_t kMinRunMarks = 5;
constexpr double kSearch = 0.08;  ///< How far from the period of the path the next mark is looked for.
constexpr double kPitchReachSeconds = 0.010;
constexpr double kAttackRise = 4.0;
constexpr double kAttackEarlierRise = 1.5;
constexpr double kAttackGapSeconds = 0.050;
constexpr std::size_t kAfterAttack = 5;  ///< Marks left out of the search after an attack.

/// The samples of the recording around one run, addressed by their place in the recording.
struct Samples {
    std::vector<float> values;
    std::int64_t first = 0;
    std::int64_t end = 0;

    [[nodiscard]] const float* at(std::int64_t frame) const noexcept { return values.data() + (frame - first); }
};

/// The period of the path at `place`, linear between frames.
[[nodiscard]] double periodAt(std::span<const PathFrame> frames, FrameRun run, std::uint32_t hop, double place) {
    const double frame = std::clamp(place / hop, static_cast<double>(run.first), static_cast<double>(run.end - 1));
    const std::size_t i = static_cast<std::size_t>(frame);
    const std::size_t j = std::min(i + 1, run.end - 1);
    const double weight = frame - static_cast<double>(i);
    return (1.0 - weight) * frames[i].period + weight * frames[j].period;
}

/// The distance from the mark to the next one in `direction` (+1 or -1), near `period`. 0: the sound ends first.
[[nodiscard]] double nextDistance(const Samples& x, double mark, double period, int direction,
                                  std::vector<double>& scores) {
    const std::int64_t centre = std::llround(mark);
    const std::int64_t rounded = std::llround(period);
    const std::int64_t half = rounded / 2;
    const std::int64_t reach = std::max<std::int64_t>(2, std::llround(kSearch * period));
    const std::int64_t lowest = rounded - reach - 1;
    const std::int64_t highest = rounded + reach + 1;
    const std::int64_t from = centre - half + std::min<std::int64_t>(0, direction * highest);
    const std::int64_t to = centre + half + std::max<std::int64_t>(0, direction * highest);
    if (from < x.first || to > x.end) {
        return 0.0;
    }

    const std::size_t size = static_cast<std::size_t>(2 * half);
    const float* window = x.at(centre - half);
    scores.resize(static_cast<std::size_t>(highest - lowest + 1));
    for (std::int64_t t = lowest; t <= highest; ++t) {
        const float* other = x.at(centre + direction * t - half);
        const double energy = core::dotProduct(other, other, size);
        scores[static_cast<std::size_t>(t - lowest)] =
            core::dotProduct(window, other, size) / std::sqrt(std::max(energy, 1e-12));
    }

    const std::size_t best =
        static_cast<std::size_t>(std::max_element(scores.begin() + 1, scores.end() - 1) - scores.begin());
    const double left = scores[best - 1];
    const double middle = scores[best];
    const double right = scores[best + 1];
    const double denominator = left - 2.0 * middle + right;
    const double offset = denominator < 0.0 ? std::clamp(0.5 * (left - right) / denominator, -0.5, 0.5) : 0.0;
    return static_cast<double>(lowest + static_cast<std::int64_t>(best)) + offset;
}

/// The marks of a run that lies between `from` and `to`, from its loudest frame outwards.
[[nodiscard]] std::vector<double> findMarks(const Samples& x, std::span<const PathFrame> frames, FrameRun run,
                                            std::uint32_t hop, double from, double to) {
    std::size_t loudest = run.first;
    for (std::size_t k = run.first; k < run.end; ++k) {
        if (frames[k].rms > frames[loudest].rms) {
            loudest = k;
        }
    }
    const std::int64_t first = static_cast<std::int64_t>(std::ceil(from));  // of the whole frames in the run
    const std::int64_t end = static_cast<std::int64_t>(std::ceil(to));
    const std::int64_t centre = std::clamp(static_cast<std::int64_t>(loudest) * hop, first, end - 1);
    const std::int64_t half = static_cast<std::int64_t>(frames[loudest].period / 2.0f);
    std::int64_t peak = centre;
    for (std::int64_t n = std::max(first, centre - half); n < std::min(end, centre + half + 1); ++n) {
        if (std::fabs(*x.at(n)) > std::fabs(*x.at(peak))) {
            peak = n;
        }
    }

    std::vector<double> scores;
    std::vector<double> marks;
    double mark = static_cast<double>(peak);
    while (true) {
        const double distance = nextDistance(x, mark, periodAt(frames, run, hop, mark), -1, scores);
        if (distance <= 0.0 || mark - distance < from) {
            break;
        }
        mark -= distance;
        marks.push_back(mark);
    }
    std::reverse(marks.begin(), marks.end());
    mark = static_cast<double>(peak);
    marks.push_back(mark);
    while (true) {
        const double distance = nextDistance(x, mark, periodAt(frames, run, hop, mark), 1, scores);
        if (distance <= 0.0 || mark + distance >= to) {
            break;
        }
        mark += distance;
        marks.push_back(mark);
    }
    return marks;
}

/// From the mean period between the first marks at least 10 ms before and after each one.
[[nodiscard]] std::vector<float> findPitches(std::span<const double> marks, std::uint32_t sampleRate) {
    const double reach = kPitchReachSeconds * sampleRate;
    std::vector<float> pitches(marks.size());
    for (std::size_t i = 0; i < marks.size(); ++i) {
        std::size_t low = i;
        while (low > 0 && marks[i] - marks[low] < reach) {
            --low;
        }
        std::size_t high = i;
        while (high + 1 < marks.size() && marks[high] - marks[i] < reach) {
            ++high;
        }
        const double period = (marks[high] - marks[low]) / static_cast<double>(high - low);
        pitches[i] = static_cast<float>(69.0 + 12.0 * std::log2(sampleRate / period / 440.0));
    }
    return pitches;
}

/// The mean of the squared differences of the samples over the period around each mark.
[[nodiscard]] std::vector<double> findEdgeEnergies(const Samples& x, std::span<const double> marks) {
    std::vector<double> energies(marks.size());
    for (std::size_t i = 0; i < marks.size(); ++i) {
        const double period = i + 1 < marks.size() ? marks[i + 1] - marks[i] : marks[i] - marks[i - 1];
        const std::int64_t from = std::max<std::int64_t>(x.first + 1, std::llround(marks[i] - period / 2.0));
        const std::int64_t to = std::min<std::int64_t>(x.end, std::llround(marks[i] + period / 2.0));
        double sum = 0.0;
        for (std::int64_t n = from; n < to; ++n) {
            const double difference = static_cast<double>(*x.at(n)) - static_cast<double>(*x.at(n - 1));
            sum += difference * difference;
        }
        energies[i] = sum / static_cast<double>(std::max<std::int64_t>(1, to - from));
    }
    return energies;
}

/// The marks at which a note is attacked: the phrase ends before each of them, and the mark is removed.
[[nodiscard]] std::vector<std::size_t> findAttacks(const Samples& x, std::span<const double> marks,
                                                   std::uint32_t sampleRate) {
    const std::vector<double> energies = findEdgeEnergies(x, marks);
    const double gap = kAttackGapSeconds * sampleRate;
    std::vector<std::size_t> attacks;
    double phraseStart = marks.front();
    for (std::size_t i = 4; i < marks.size(); ++i) {
        const double before = std::max({energies[i - 2], energies[i - 3], energies[i - 4]});
        if (energies[i] <= kAttackRise * before) {
            continue;
        }
        const std::size_t at = energies[i - 1] > kAttackEarlierRise * before ? i - 1 : i;
        if (marks[at] - phraseStart <= gap || marks.back() - marks[at] <= gap) {
            continue;
        }
        attacks.push_back(at);
        phraseStart = marks[at + 1];
        i = at + kAfterAttack - 1;  // the loop adds the last one
    }
    return attacks;
}

}  // namespace

std::vector<FrameRun> findRuns(std::span<const PathFrame> frames) {
    std::vector<FrameRun> runs;
    std::size_t first = 0;
    while (first < frames.size()) {
        if (frames[first].period <= 0.0f) {
            ++first;
            continue;
        }
        std::size_t end = first;
        while (end < frames.size() && end - first < kMaxRunFrames && frames[end].period > 0.0f) {
            ++end;
        }
        if (end - first >= kMinRunFrames) {
            runs.push_back({first, end});
        }
        first = end;
    }
    return runs;
}

void appendRunMarks(core::ISampleSource& sound, std::uint32_t sampleRate, std::uint32_t hop,
                    std::span<const PathFrame> frames, FrameRun run, PeriodMarks& result) {
    // From half a frame before the first frame to half a frame after the last: not whole numbers when a hop is odd.
    const std::int64_t length = static_cast<std::int64_t>(sound.numFrames());
    const double halfFrame = hop / 2.0;
    const double from = std::max(0.0, static_cast<double>(run.first) * hop - halfFrame);
    const double to = std::min(static_cast<double>(length), static_cast<double>(run.end) * hop - halfFrame);
    if (from >= to) {
        return;
    }

    float longest = 0.0f;
    for (std::size_t k = run.first; k < run.end; ++k) {
        longest = std::max(longest, frames[k].period);
    }
    // The windows compared reach less than two periods beyond a mark.
    const std::int64_t margin = static_cast<std::int64_t>(2.0f * longest) + 8;
    Samples x;
    x.first = std::max<std::int64_t>(0, static_cast<std::int64_t>(from) - margin);
    x.end = std::min(length, static_cast<std::int64_t>(to) + 1 + margin);
    x.values.resize(static_cast<std::size_t>(x.end - x.first));
    sound.read(static_cast<std::uint64_t>(x.first), x.values);

    const std::vector<double> marks = findMarks(x, frames, run, hop, from, to);
    if (marks.size() < kMinRunMarks) {
        return;
    }
    const std::vector<float> pitches = findPitches(marks, sampleRate);
    const std::vector<std::size_t> attacks = findAttacks(x, marks, sampleRate);

    std::size_t next = 0;  // of the attacks
    std::uint32_t phraseStart = static_cast<std::uint32_t>(result.marks.size());
    for (std::size_t i = 0; i < marks.size(); ++i) {
        if (next < attacks.size() && attacks[next] == i) {
            const std::uint32_t end = static_cast<std::uint32_t>(result.marks.size());
            result.phrases.push_back({phraseStart, end});
            phraseStart = end;
            ++next;
            continue;
        }
        result.marks.push_back(marks[i]);
        result.pitches.push_back(pitches[i]);
    }
    result.phrases.push_back({phraseStart, static_cast<std::uint32_t>(result.marks.size())});
}

}  // namespace muffledduck::tune
