#include "TautString.hpp"

#include <algorithm>
#include <limits>

namespace muffledduck::beat {

std::vector<Knot> stringOf(const std::vector<Aim>& aims, double within) {
    std::vector<Knot> knots;
    const std::size_t size = aims.size();
    if (size == 0) {
        return knots;
    }
    const auto low = [&aims, within](std::size_t i) { return aims[i].by - within; };
    const auto high = [&aims, within](std::size_t i) { return aims[i].by + within; };

    // How long one constant does.
    std::size_t lowest = 0;
    std::size_t highest = 0;
    std::size_t from = size;
    double value = 0.0;
    for (std::size_t i = 1; i < size; ++i) {
        if (low(i) > high(highest)) {
            from = highest;
            value = high(highest);
            break;
        }
        if (high(i) < low(lowest)) {
            from = lowest;
            value = low(lowest);
            break;
        }
        if (low(i) > low(lowest)) {
            lowest = i;
        }
        if (high(i) < high(highest)) {
            highest = i;
        }
    }
    if (from == size) {
        const double constant = std::clamp(0.0, low(lowest), high(highest));
        if (constant != 0.0) {
            knots.push_back({0, constant});
        }
        return knots;
    }
    knots.push_back({from, value});

    while (from + 1 < size) {
        // The slopes from the last knot that pass all beats so far.
        double least = -std::numeric_limits<double>::infinity();
        double most = std::numeric_limits<double>::infinity();
        std::size_t leastAt = from;
        std::size_t mostAt = from;
        std::size_t next = size;
        double nextValue = 0.0;
        for (std::size_t i = from + 1; i < size; ++i) {
            const double run = aims[i].at - aims[from].at;
            const double down = (low(i) - value) / run;
            const double up = (high(i) - value) / run;
            if (down > most) {
                next = mostAt;
                nextValue = high(mostAt);
                break;
            }
            if (up < least) {
                next = leastAt;
                nextValue = low(leastAt);
                break;
            }
            if (down >= least) {
                least = down;
                leastAt = i;
            }
            if (up <= most) {
                most = up;
                mostAt = i;
            }
        }
        if (next == size) {
            if (least <= 0.0 && most >= 0.0) {
                break;
            }
            next = least > 0.0 ? leastAt : mostAt;
            nextValue = least > 0.0 ? low(next) : high(next);
        }
        from = next;
        value = nextValue;
        knots.push_back({from, value});
    }
    return knots;
}

double slopeOf(const std::vector<Aim>& aims, const std::vector<Knot>& knots, std::size_t i) {
    if (i == 0 || i >= knots.size()) {
        return 0.0;
    }
    return (knots[i].by - knots[i - 1].by) / (aims[knots[i].beat].at - aims[knots[i - 1].beat].at);
}

bool inLimits(double speed, double slope) {
    return 1.0 + slope > 0.0 && speed / (1.0 + slope) >= kSlowest - 1e-9 && speed / (1.0 + slope) <= kFastest + 1e-9;
}

}  // namespace muffledduck::beat
