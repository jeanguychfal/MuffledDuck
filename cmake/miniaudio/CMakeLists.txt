# miniaudio: one public-domain header, kept in third_party/. A target of its own, shared by the devices (audio) and the
# decoders (io). Its settings are definitions of the target, so that every user of the header has the same ones.
find_package(Threads REQUIRED)

# Our strict warning flags do not apply to third-party code.
add_library(md_miniaudio STATIC MiniaudioImplementation.cpp)
target_include_directories(md_miniaudio SYSTEM PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/../../third_party/miniaudio)
# Only the low-level device API and the decoders are used: leave the rest out of the build.
target_compile_definitions(md_miniaudio PUBLIC
  MA_NO_ENCODING
  MA_NO_GENERATION
  MA_NO_RESOURCE_MANAGER
  MA_NO_NODE_GRAPH
  MA_NO_ENGINE)
if(ANDROID)
  target_compile_definitions(md_miniaudio PUBLIC MA_NO_DEVICE_IO)  # the phone's devices are Oboe's
endif()
target_link_libraries(md_miniaudio PUBLIC Threads::Threads ${CMAKE_DL_LIBS})
if(NOT WIN32 AND NOT APPLE)
  target_link_libraries(md_miniaudio PUBLIC m)
endif()
set_target_properties(md_miniaudio PROPERTIES FOLDER external)
