cmake_minimum_required(VERSION 3.22)
project(MuffledDuck VERSION 0.1.0 LANGUAGES CXX)

# Building only the libraries (as the Android app does) skips tests and apps.
option(MD_BUILD_TESTS "Build unit tests" ${PROJECT_IS_TOP_LEVEL})
option(MD_BUILD_APPS "Build desktop apps" ${PROJECT_IS_TOP_LEVEL})
option(MD_WARNINGS_AS_ERRORS "Treat compiler warnings as errors" OFF)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_EXPORT_COMPILE_COMMANDS ON)

include(cmake/Warnings.cmake)

add_subdirectory(core)
add_subdirectory(plugins)
add_subdirectory(io)

if(MD_BUILD_APPS)
  add_subdirectory(apps/cli)
endif()

if(MD_BUILD_TESTS)
  enable_testing()
  add_subdirectory(tests)
endif()
