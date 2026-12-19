// The miniaudio implementation, in its own translation unit and target so that our strict
// warning flags do not apply to third-party code.
#include "MiniaudioConfig.hpp"

#define MINIAUDIO_IMPLEMENTATION
#include <miniaudio.h>
