# Use an installed GoogleTest when there is one (offline/sandboxed builds),
# otherwise download a pinned version.
find_package(GTest 1.14 CONFIG QUIET)
if(NOT GTest_FOUND)
  include(FetchContent)
  FetchContent_Declare(googletest
    URL https://github.com/google/googletest/archive/refs/tags/v1.15.2.tar.gz
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE)
  set(gtest_force_shared_crt ON CACHE BOOL "" FORCE)  # match MSVC runtime
  set(INSTALL_GTEST OFF CACHE BOOL "" FORCE)
  set(CMAKE_FOLDER external)
  FetchContent_MakeAvailable(googletest)
  set(CMAKE_FOLDER tests)
endif()

add_executable(md_tests
  support/SignalMath.hpp
  core/AudioBufferTest.cpp
  core/DecibelsTest.cpp
  core/LinearSmootherTest.cpp
  core/ProcessorChainTest.cpp
  core/SineGeneratorTest.cpp
  plugins/GainTest.cpp
  io/WavFileTest.cpp)
target_include_directories(md_tests PRIVATE .)
target_link_libraries(md_tests PRIVATE
  muffledduck::core muffledduck::plugin_gain muffledduck::io GTest::gtest_main)
md_set_warnings(md_tests)

include(GoogleTest)
gtest_discover_tests(md_tests)
