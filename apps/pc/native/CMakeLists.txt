# muffledduck_jni of the Compose PC app (docs/adr/0007): the phone's bridge with miniaudio, and the functions of the
# system. Built with MD_BUILD_PC_JNI in a folder of its own; on Windows also with
# CMAKE_MSVC_RUNTIME_LIBRARY=MultiThreaded, so that the DLL needs only Windows' own DLLs.
find_package(JNI REQUIRED)

if(WIN32)
  set(shell WindowsShell.cpp)
  set(platform windows-x64)
else()
  set(shell LinuxShell.cpp)
  set(platform linux-x64)
endif()

add_library(muffledduck_jni SHARED
  ${PROJECT_SOURCE_DIR}/bridge/jni/BeatJni.cpp
  ${PROJECT_SOURCE_DIR}/bridge/jni/ImportJni.cpp
  ${PROJECT_SOURCE_DIR}/bridge/jni/JniBridge.cpp
  ${PROJECT_SOURCE_DIR}/bridge/jni/PitchJni.cpp
  ${PROJECT_SOURCE_DIR}/bridge/jni/TrackJni.cpp
  JniPlatformPc.cpp
  PcJni.cpp
  PcShell.hpp
  ${shell})
target_include_directories(muffledduck_jni PRIVATE ${PROJECT_SOURCE_DIR}/bridge/jni)
target_include_directories(muffledduck_jni SYSTEM PRIVATE ${JNI_INCLUDE_DIRS})
target_link_libraries(muffledduck_jni PRIVATE muffledduck::bridge muffledduck::audio_miniaudio)
md_set_warnings(muffledduck_jni)

if(WIN32)
  target_compile_definitions(muffledduck_jni PRIVATE UNICODE _UNICODE NOMINMAX WIN32_LEAN_AND_MEAN _WIN32_WINNT=0x0A00)
  target_link_libraries(muffledduck_jni PRIVATE ole32 shell32 uuid)
endif()

# Where Gradle packages it from. $<1:...> keeps Visual Studio from adding a folder per configuration.
set(output ${CMAKE_CURRENT_SOURCE_DIR}/../build/native/${platform})
set_target_properties(muffledduck_jni PROPERTIES
  LIBRARY_OUTPUT_DIRECTORY $<1:${output}>
  RUNTIME_OUTPUT_DIRECTORY $<1:${output}>)
