add_executable(muffledduck-cli main.cpp)
target_link_libraries(muffledduck-cli PRIVATE muffledduck::core muffledduck::plugin_gain muffledduck::io)
md_set_warnings(muffledduck-cli)

# Visual Studio debugger (F5): generate a tone into the build folder.
# Change these in the project's Properties > Debugging to try other commands.
set_target_properties(muffledduck-cli PROPERTIES
  VS_DEBUGGER_COMMAND_ARGUMENTS "--tone 440 --seconds 2 --gain-db -12 debug_tone.wav"
  VS_DEBUGGER_WORKING_DIRECTORY "${CMAKE_BINARY_DIR}")
