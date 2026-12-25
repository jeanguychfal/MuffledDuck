add_executable(muffledduck-cli
  main.cpp
  Arguments.hpp
  Commands.hpp
  CommonOptions.cpp
  MatchCommand.cpp
  PitchCommand.cpp
  ProcessCommand.cpp
  StretchCommand.cpp
  TunerCommand.cpp)
target_link_libraries(muffledduck-cli PRIVATE
  muffledduck::core
  muffledduck::plugin_gain
  muffledduck::io
  muffledduck::dsp
  muffledduck::tempo
  muffledduck::beat
  muffledduck::profiles
  muffledduck::engine
  muffledduck::audio_wav
  muffledduck::audio_miniaudio)
md_set_warnings(muffledduck-cli)

# Visual Studio debugger (F5): a live tuner on a synthetic guitar tone (no microphone needed).
# Change these in the project's Properties > Debugging to try other commands, e.g. "tuner".
set_target_properties(muffledduck-cli PROPERTIES
  VS_DEBUGGER_COMMAND_ARGUMENTS "tuner --synth 110 --timbre guitar --seconds 10"
  VS_DEBUGGER_WORKING_DIRECTORY "${CMAKE_BINARY_DIR}")
