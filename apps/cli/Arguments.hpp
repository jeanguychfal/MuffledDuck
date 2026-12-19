#pragma once

#include <optional>
#include <stdexcept>
#include <string>
#include <vector>

namespace muffledduck::cli {

class UsageError : public std::runtime_error {
public:
    using std::runtime_error::runtime_error;
};

/// Minimal "--name value" / "--flag" / positional argument reader.
class Arguments {
public:
    explicit Arguments(std::vector<std::string> args) : m_args(std::move(args)), m_used(m_args.size(), false) {}

    /// Value of --name, removed from the list. Throws UsageError if --name has no value.
    std::optional<std::string> option(const std::string& name) {
        for (std::size_t i = 0; i < m_args.size(); ++i) {
            if (!m_used[i] && m_args[i] == name) {
                if (i + 1 >= m_args.size()) {
                    throw UsageError(name + " needs a value");
                }
                m_used[i] = true;
                m_used[i + 1] = true;
                return m_args[i + 1];
            }
        }
        return std::nullopt;
    }
    std::optional<double> number(const std::string& name) {
        const std::optional<std::string> text = option(name);
        if (!text) {
            return std::nullopt;
        }
        try {
            return std::stod(*text);
        } catch (const std::exception&) {
            throw UsageError(name + " needs a number, got '" + *text + "'");
        }
    }
    bool flag(const std::string& name) {
        for (std::size_t i = 0; i < m_args.size(); ++i) {
            if (!m_used[i] && m_args[i] == name) {
                m_used[i] = true;
                return true;
            }
        }
        return false;
    }
    /// What is left. Throws UsageError on an unknown --option.
    std::vector<std::string> positionals() {
        std::vector<std::string> result;
        for (std::size_t i = 0; i < m_args.size(); ++i) {
            if (m_used[i]) {
                continue;
            }
            if (m_args[i].starts_with("--")) {
                throw UsageError("unknown option " + m_args[i]);
            }
            result.push_back(m_args[i]);
        }
        return result;
    }

private:
    std::vector<std::string> m_args;
    std::vector<bool> m_used;
};

}  // namespace muffledduck::cli
