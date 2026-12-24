# miniaudio: one public-domain header, pinned and checked by hash. A target of its own, shared by the devices (audio)
# and the decoders (io). Its settings are definitions of the target, so that every user of the header has the same ones.
set(MD_MINIAUDIO_DIR ${CMAKE_BINARY_DIR}/external/miniaudio)
if(NOT EXISTS ${MD_MINIAUDIO_DIR}/miniaudio.h)
  message(STATUS "Downloading miniaudio 0.11.26")
  file(DOWNLOAD
    https://raw.githubusercontent.com/mackron/miniaudio/0.11.26/miniaudio.h
    ${MD_MINIAUDIO_DIR}/miniaudio.h
    EXPECTED_HASH SHA256=6b376c7fbb1352ba1e0e432ab66069b335ea9405e45cb6c30b97ef0f3c9c3e0e
    TLS_VERIFY ON)
endif()

find_package(Threads REQUIRED)

# Our strict warning flags do not apply to third-party code.
add_library(md_miniaudio STATIC MiniaudioImplementation.cpp)
target_include_directories(md_miniaudio SYSTEM PUBLIC ${MD_MINIAUDIO_DIR})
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
