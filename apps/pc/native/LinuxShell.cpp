// Linux only has to build and pass its tests: the system's functions do little here.

#include "PcShell.hpp"

#include <time.h>

namespace muffledduck::pc {
namespace {

std::int64_t milliseconds(clockid_t clock) noexcept {
    timespec time{};
    clock_gettime(clock, &time);
    return static_cast<std::int64_t>(time.tv_sec) * 1000 + time.tv_nsec / 1'000'000;
}

}  // namespace

std::optional<std::u8string> musicFolder() {
    return std::nullopt;
}

bool showInFolder(const std::filesystem::path& /*file*/) {
    return false;  // Kotlin opens the folder instead
}

void keepAwake(bool /*on*/) {}

std::int64_t sleptMs() noexcept {
    // CLOCK_BOOTTIME counts the time asleep, CLOCK_MONOTONIC does not.
    return milliseconds(CLOCK_BOOTTIME) - milliseconds(CLOCK_MONOTONIC);
}

}  // namespace muffledduck::pc
