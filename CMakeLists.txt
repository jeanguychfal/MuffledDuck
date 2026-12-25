cmake_minimum_required(VERSION 3.22)
project(MuffledDuck VERSION 0.1.0 LANGUAGES CXX)

# Building only the libraries (as the Android app does) skips tests and apps.
option(MD_BUILD_TESTS "Build unit tests" ${PROJECT_IS_TOP_LEVEL})
option(MD_BUILD_APPS "Build desktop apps" ${PROJECT_IS_TOP_LEVEL})
option(MD_BUILD_DESKTOP_GUI "Build the desktop GUI (fetches Dear ImGui, ImPlot and, if needed, GLFW)" ${PROJECT_IS_TOP_LEVEL})
option(MD_BUILD_PC_JNI "Build the native library of the Compose PC app (needs a JDK)" OFF)
option(MD_WARNINGS_AS_ERRORS "Treat compiler warnings as errors" OFF)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_EXPORT_COMPILE_COMMANDS ON)

include(cmake/Warnings.cmake)

if(MD_BUILD_PC_JNI)
  set(CMAKE_POSITION_INDEPENDENT_CODE ON)  # the static libraries go into a shared one
endif()

# Visual Studio builds one project's .cpp files one after another unless /MP is set.
if(MSVC AND CMAKE_GENERATOR MATCHES "Visual Studio")
  add_compile_options(/MP)
endif()

# IDEs (Visual Studio, ...) group projects into these solution folders.
set_property(GLOBAL PROPERTY USE_FOLDERS ON)

# Third party, used by io (decoding) and audio (devices).
add_subdirectory(cmake/miniaudio)

set(CMAKE_FOLDER libs)
add_subdirectory(core)
add_subdirectory(dsp)
add_subdirectory(profiles)
add_subdirectory(plugins)
add_subdirectory(io)
add_subdirectory(edit)
add_subdirectory(mix)
add_subdirectory(tune)
add_subdirectory(tempo)
add_subdirectory(beat)
add_subdirectory(audio)
add_subdirectory(engine)
add_subdirectory(bridge)
if(MD_BUILD_PC_JNI)
  add_subdirectory(apps/pc/native)
endif()

if(MD_BUILD_APPS)
  set(CMAKE_FOLDER apps)
  add_subdirectory(apps/cli)
  if(MD_BUILD_DESKTOP_GUI)
    add_subdirectory(apps/desktop)
  endif()
  # Visual Studio: F5 starts the desktop tuner (or the CLI when the GUI is not built).
  if(MD_BUILD_DESKTOP_GUI)
    set_property(DIRECTORY ${PROJECT_SOURCE_DIR} PROPERTY VS_STARTUP_PROJECT muffledduck-desktop)
  else()
    set_property(DIRECTORY ${PROJECT_SOURCE_DIR} PROPERTY VS_STARTUP_PROJECT muffledduck-cli)
  endif()
endif()

if(MD_BUILD_TESTS)
  set(CMAKE_FOLDER tests)
  enable_testing()
  add_subdirectory(tests)
endif()
unset(CMAKE_FOLDER)
