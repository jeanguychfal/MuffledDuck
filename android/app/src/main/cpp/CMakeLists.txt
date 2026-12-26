cmake_minimum_required(VERSION 3.22.1)
project(muffledduck_android LANGUAGES CXX)

# Pull in the shared C++ libraries from the repository root (tests and desktop apps
# are off because the root project is not top-level here).
set(MD_ROOT ${CMAKE_CURRENT_SOURCE_DIR}/../../../../..)
add_subdirectory(${MD_ROOT} muffledduck)

find_package(oboe REQUIRED CONFIG)

add_library(muffledduck_jni SHARED
  ${MD_ROOT}/bridge/jni/BeatJni.cpp
  ${MD_ROOT}/bridge/jni/ImportJni.cpp
  ${MD_ROOT}/bridge/jni/JniBridge.cpp
  ${MD_ROOT}/bridge/jni/PitchJni.cpp
  ${MD_ROOT}/bridge/jni/TrackJni.cpp
  AudioEngine.cpp
  JniPlatformAndroid.cpp
  OboeInputSource.cpp)
target_include_directories(muffledduck_jni PRIVATE ${MD_ROOT}/bridge/jni)
target_link_libraries(muffledduck_jni PRIVATE
  muffledduck::bridge
  oboe::oboe
  log)
md_set_warnings(muffledduck_jni)
