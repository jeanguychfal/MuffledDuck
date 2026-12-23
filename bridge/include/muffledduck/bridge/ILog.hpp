#pragma once

#include <cctype>
#include <cstddef>
#include <string>
#include <string_view>

namespace muffledduck::bridge {

enum class LogLevel { Info, Warning, Error };

/// Where the bridge writes its log lines: logcat on the phone, a file on the PC.
class ILog {
public:
    virtual ~ILog() = default;

    /// Any thread but the audio thread. Never a recording's name or path.
    virtual void write(LogLevel level, const std::string& line) noexcept = 0;
};

/// How much of an error's message can be logged: up to its first absolute path, `/...`, `\...` or `C:...`,
/// which could hold a name that the user typed.
[[nodiscard]] inline std::size_t lengthBeforePath(std::string_view message) noexcept {
    for (std::size_t i = 0; i < message.size(); ++i) {
        const bool startsWord = i == 0 || std::isalnum(static_cast<unsigned char>(message[i - 1])) == 0;
        const bool isRoot = message[i] == '\\' || (message[i] == '/' && startsWord);
        const bool isDrive = startsWord && std::isalpha(static_cast<unsigned char>(message[i])) != 0 &&
                             i + 2 < message.size() && message[i + 1] == ':' &&
                             (message[i + 2] == '\\' || message[i + 2] == '/');
        if (isRoot || isDrive) {
            return i;
        }
    }
    return message.size();
}

/// Logs "<what>: <message>" as an error, with `<file>` in place of everything from the first path on.
inline void logFailure(ILog& log, const char* what, const char* message) noexcept {
    try {
        const std::string_view whole(message);
        const std::size_t length = lengthBeforePath(whole);
        std::string line = std::string(what) + ": ";
        line += whole.substr(0, length);
        if (length < whole.size()) {
            line += "<file>";
        }
        log.write(LogLevel::Error, line);
    } catch (...) {
        log.write(LogLevel::Error, "out of memory");  // short enough to need no memory
    }
}

}  // namespace muffledduck::bridge
