#pragma once

#include <cstdint>
#include <filesystem>
#include <optional>
#include <string>

/// What the PC app asks of its system, and the log lines of its native side.
namespace muffledduck::pc {

// ---- WindowsShell.cpp or LinuxShell.cpp ----

/// The user's Music folder, or nothing: Kotlin then uses ~/Music.
[[nodiscard]] std::optional<std::u8string> musicFolder();
/// Opens the file manager with the file selected. False if it could not. Blocks.
[[nodiscard]] bool showInFolder(const std::filesystem::path& file);
/// Keeps the computer and its screen from going to sleep by themselves. Any thread.
void keepAwake(bool on);
/// Time this computer has slept since it started. Any thread.
[[nodiscard]] std::int64_t sleptMs() noexcept;

// ---- JniPlatformPc.cpp ----

/// The lines written since the last call, each ended by '\n'; empty if there are none.
[[nodiscard]] std::string drainLog();

}  // namespace muffledduck::pc
