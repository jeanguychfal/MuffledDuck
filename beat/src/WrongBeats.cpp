#include "WrongBeats.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <limits>

namespace muffledduck::beat {
namespace {

// The prices (ADR 0024): tuned on made beats, to be looked at again on real takes.
constexpr double kDropPrice = 1.0;
constexpr double kEndDropPrice = 0.7;  ///< Of one of the first or last beats.
constexpr std::size_t kEndBeats = 3;
constexpr double kKink = 0.045;          ///< Seconds: a change of speed that puts a beat this far off costs 1.
constexpr double kMostPrice = 1.9;       ///< Of one change of speed.
constexpr double kWiderGap = 1.5;        ///< Of the shorter gap: the longer one counts for no more.
constexpr double kHard = 1.0;            ///< A price from which a change of speed is a hard one.
constexpr std::size_t kMostSkipped = 8;  ///< Beats left out in a row.
constexpr std::size_t kFewestJudged = 4;
constexpr double kNoHarm = 0.05;  ///< Seconds from the string of the others.
constexpr std::size_t kFewestForTotal = 8;
constexpr double kMostTotal = 0.5;  ///< The price of all, for each found beat.

/// The price of keeping `i` between the kept beats `a` and `b`.
[[nodiscard]] double priceOf(const std::vector<Aim>& x, std::size_t a, std::size_t i, std::size_t b) {
    const double before = x[i].at - x[a].at;
    const double after = x[b].at - x[i].at;
    const double change = std::fabs((x[b].by - x[i].by) / after - (x[i].by - x[a].by) / before);
    const double off = change * std::min(std::max(before, after) / 2.0, kWiderGap * std::min(before, after));
    return std::min(off / kKink * (off / kKink), kMostPrice);
}

/// How far `by` is, at beat `i`, from the line between the two beside it.
[[nodiscard]] double kinkOf(const std::vector<Aim>& x, std::size_t i, double by) {
    const Aim& before = x[i - 1];
    const Aim& after = x[i + 1];
    const double share = (x[i].at - before.at) / (after.at - before.at);
    return std::fabs(by - before.by - share * (after.by - before.by));
}

/// Step 1: the found beats. One whose line is a mark of the leader is taken without the mark's bump where that fits the
/// beats beside it better. `places` gets where each is in `aims`.
[[nodiscard]] std::vector<Aim> foundOf(const std::vector<Aim>& aims, std::vector<std::size_t>& places) {
    std::vector<Aim> found;
    for (std::size_t i = 0; i < aims.size(); ++i) {
        Aim aim = aims[i];
        if (aim.mark) {
            continue;
        }
        if (aim.bump != 0.0 && i > 0 && i + 1 < aims.size() &&
            kinkOf(aims, i, aim.by - aim.bump) < kinkOf(aims, i, aim.by)) {
            aim.by -= aim.bump;
        }
        found.push_back(aim);
        places.push_back(i);
    }
    return found;
}

struct Choice {
    std::vector<bool> out;  ///< Of each beat: left out.
    double price = 0;       ///< Of all of it.
};

/// The beats of `x` that are kept. None left out.
[[nodiscard]] std::vector<std::size_t> keptOf(const std::vector<bool>& out) {
    std::vector<std::size_t> kept;
    for (std::size_t i = 0; i < out.size(); ++i) {
        if (!out[i]) {
            kept.push_back(i);
        }
    }
    return kept;
}

/// Steps 2 and 3: the cheapest way through the beats, by dynamic programming. A state is the last kept beat and how
/// many were skipped before it.
class Cheapest {
public:
    explicit Cheapest(const std::vector<Aim>& x) : m_x(x), m_dropped(x.size() + 1, 0.0), m_states(x.size()) {
        for (std::size_t i = 0; i < x.size(); ++i) {
            const bool atEnd = i < kEndBeats || i + kEndBeats >= x.size();
            m_dropped[i + 1] = m_dropped[i] + (atEnd ? kEndDropPrice : kDropPrice);
        }
    }

    [[nodiscard]] Choice choose() {
        for (std::size_t i = 1; i < m_x.size(); ++i) {
            for (std::size_t skipped = 0; skipped <= kMostSkipped && skipped < i; ++skipped) {
                m_states[i][skipped] = stateOf(i, skipped);
            }
        }
        return best();
    }

private:
    struct State {
        double price = std::numeric_limits<double>::infinity();
        std::size_t before = 0;  ///< The beats skipped before the kept beat before this one.
        bool first = false;      ///< The kept beat before this one is the first one kept.
    };

    /// The price of the beats after `from` and before `to`, left out.
    [[nodiscard]] double dropped(std::size_t from, std::size_t to) const { return m_dropped[to] - m_dropped[from]; }

    [[nodiscard]] State stateOf(std::size_t i, std::size_t skipped) const {
        const std::size_t last = i - skipped - 1;
        State state;
        if (last <= kMostSkipped) {
            state = {m_dropped[last] + dropped(last + 1, i), 0, true};
        }
        for (std::size_t before = 0; before <= kMostSkipped && before < last; ++before) {
            const double price =
                m_states[last][before].price + dropped(last + 1, i) + priceOf(m_x, last - before - 1, last, i);
            if (price < state.price) {
                state = {price, before, false};
            }
        }
        return state;
    }

    /// The cheapest end, and the way back from it.
    [[nodiscard]] Choice best() const {
        const std::size_t size = m_x.size();
        Choice choice{std::vector<bool>(size, true), std::numeric_limits<double>::infinity()};
        std::size_t at = 0;
        std::size_t skipped = 0;
        for (std::size_t i = size - 1; i > 0 && i + kMostSkipped + 1 >= size; --i) {
            for (std::size_t s = 0; s <= kMostSkipped; ++s) {
                const double price = m_states[i][s].price + dropped(i + 1, size);
                if (price < choice.price) {
                    choice.price = price;
                    at = i;
                    skipped = s;
                }
            }
        }
        while (true) {
            const State& state = m_states[at][skipped];
            const std::size_t last = at - skipped - 1;
            choice.out[at] = false;
            choice.out[last] = false;
            if (state.first) {
                return choice;
            }
            at = last;
            skipped = state.before;
        }
    }

    const std::vector<Aim>& m_x;
    std::vector<double> m_dropped;  ///< The price of leaving out all the beats before each.
    std::vector<std::array<State, kMostSkipped + 1>> m_states;
};

/// Step 4: a hard change that stays. Near an end, what is past it is not known: all of that is left out. Elsewhere the
/// beat itself is.
void dropHard(const std::vector<Aim>& x, std::vector<bool>& out) {
    const std::vector<std::size_t> kept = keptOf(out);
    std::vector<std::size_t> hard;  ///< Places in `kept`.
    for (std::size_t i = 1; i + 1 < kept.size(); ++i) {
        if (priceOf(x, kept[i - 1], kept[i], kept[i + 1]) >= kHard) {
            hard.push_back(i);
        }
    }
    const std::size_t end = std::min(kMostSkipped, kept.size() / 4);
    std::size_t from = 0;
    std::size_t to = kept.size();
    for (const std::size_t i : hard) {
        if (i <= end) {
            from = i;
        }
    }
    for (auto i = hard.rbegin(); i != hard.rend(); ++i) {
        if (*i + end + 1 >= kept.size()) {
            to = *i + 1;
        }
    }
    for (std::size_t i = 0; i < kept.size(); ++i) {
        if (i < from || i >= to) {
            out[kept[i]] = true;
        }
    }
    for (const std::size_t i : hard) {
        if (i > from && i + 1 < to) {
            out[kept[i]] = true;
        }
    }
}

/// Step 5: a beat that the string of the others passes near enough bends nothing, and is kept after all.
void keepHarmless(const std::vector<Aim>& aims, std::vector<bool>& out) {
    std::vector<Aim> others;
    for (std::size_t i = 0; i < aims.size(); ++i) {
        if (!out[i]) {
            others.push_back(aims[i]);
        }
    }
    const std::vector<Knot> knots = stringOf(others, kWithin);
    std::size_t next = 0;  // The first knot at or after the beat.
    for (std::size_t i = 0; i < aims.size(); ++i) {
        while (next < knots.size() && others[knots[next].beat].at < aims[i].at) {
            ++next;
        }
        if (!out[i]) {
            continue;
        }
        double there = 0.0;
        if (next == 0) {
            there = knots.empty() ? 0.0 : knots.front().by;
        } else if (next == knots.size()) {
            there = knots.back().by;
        } else {
            there = knots[next - 1].by + slopeOf(others, knots, next) * (aims[i].at - others[knots[next - 1].beat].at);
        }
        out[i] = std::fabs(aims[i].by - there) > kNoHarm;
    }
}

/// The beat of a part that is heard outside the limits which is the farthest from the line between the two beside it.
/// The number of beats: none.
[[nodiscard]] std::size_t outOfLimits(const std::vector<Aim>& aims, double speed) {
    const std::vector<Knot> knots = stringOf(aims, kWithin);
    std::size_t worst = aims.size();
    double farthest = -1.0;
    for (std::size_t i = 0; i < knots.size(); ++i) {
        if (inLimits(speed, slopeOf(aims, knots, i)) && inLimits(speed, slopeOf(aims, knots, i + 1))) {
            continue;
        }
        const std::size_t beat = knots[i].beat;
        const double off = beat > 0 && beat + 1 < aims.size() ? kinkOf(aims, beat, aims[beat].by) : 0.0;
        if (off > farthest) {
            worst = beat;
            farthest = off;
        }
    }
    return worst;
}

}  // namespace

bool dropWrong(std::vector<Aim>& aims, double speed, std::vector<double>& leftOut) {
    const std::size_t all = aims.size();
    std::vector<bool> out(all, false);
    std::vector<std::size_t> places;
    const std::vector<Aim> found = foundOf(aims, places);
    double price = 0.0;
    if (found.size() >= kFewestJudged) {
        Choice choice = Cheapest(found).choose();
        price = choice.price;
        dropHard(found, choice.out);
        for (std::size_t i = 0; i < found.size(); ++i) {
            out[places[i]] = choice.out[i];
        }
        keepHarmless(aims, out);
    }
    std::vector<Aim> kept;
    for (std::size_t i = 0; i < all; ++i) {
        if (out[i]) {
            leftOut.push_back(aims[i].time);
        } else {
            kept.push_back(aims[i]);
        }
    }
    aims = std::move(kept);
    // Step 7: marks too.
    while (4 * leftOut.size() <= all) {
        const std::size_t worst = outOfLimits(aims, speed);
        if (worst == aims.size()) {
            break;
        }
        leftOut.push_back(aims[worst].time);
        aims.erase(aims.begin() + static_cast<std::ptrdiff_t>(worst));
    }
    std::sort(leftOut.begin(), leftOut.end());
    // Step 8.
    const bool noTempo = found.size() >= kFewestForTotal && price > kMostTotal * static_cast<double>(found.size());
    return 4 * leftOut.size() <= all && !noTempo;
}

}  // namespace muffledduck::beat
