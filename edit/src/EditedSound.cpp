#include "muffledduck/edit/EditedSound.hpp"

#include <stdexcept>
#include <utility>

namespace muffledduck::edit {
namespace {

/// The sound after the edits of a session of its own.
class EditedSource final : public core::ISampleSource {
public:
    EditedSource(std::unique_ptr<core::ISampleSource> original, double sampleRate, std::span<const Edit> edits)
        : m_session(std::move(original), sampleRate) {
        for (const Edit& edit : edits) {
            if (!m_session.apply(edit.kind, edit.range)) {
                throw std::invalid_argument("an edit is refused");
            }
        }
    }

    [[nodiscard]] std::uint64_t numFrames() const noexcept override { return m_session.sound().numFrames(); }

    void read(std::uint64_t first, std::span<float> out) override { m_session.sound().read(first, out); }

private:
    mutable EditSession m_session;  ///< Its sound() is not const, and numFrames() changes nothing.
};

}  // namespace

std::unique_ptr<core::ISampleSource> editedSound(std::unique_ptr<core::ISampleSource> original, double sampleRate,
                                                 std::span<const Edit> edits) {
    if (!original) {
        throw std::invalid_argument("no sound to edit");
    }
    if (edits.empty()) {
        return original;
    }
    return std::make_unique<EditedSource>(std::move(original), sampleRate, edits);
}

}  // namespace muffledduck::edit
