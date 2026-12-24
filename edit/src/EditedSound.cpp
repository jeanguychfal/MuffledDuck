#include "muffledduck/edit/EditedSound.hpp"

namespace muffledduck::edit {

std::unique_ptr<core::ISampleSource> editedSound(std::unique_ptr<core::ISampleSource> original, double,
                                                 std::span<const Edit>) {
    return original;
}

}  // namespace muffledduck::edit
