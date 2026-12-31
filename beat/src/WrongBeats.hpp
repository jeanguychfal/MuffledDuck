#pragma once

#include "TautString.hpp"

#include <vector>

namespace muffledduck::beat {

// Pure. Which beats are wrong: ADR 0024, "Wrong beats".

/// Leaves the wrong beats out of `aims`, and adds their sound times to `leftOut`, in order. Only found beats are
/// judged, all together: the cheapest way through them is kept, where a beat left out has a price and so has each
/// sudden change of speed between the beats kept. `speed` is that of the track, for its limits of 70 to 150%, where
/// marks are left out too. False: not sure, over a quarter left out, beats with no tempo, or a part stays out of the
/// limits.
[[nodiscard]] bool dropWrong(std::vector<Aim>& aims, double speed, std::vector<double>& leftOut);

}  // namespace muffledduck::beat
