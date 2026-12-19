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

# pocketfft: a trusted FFT, used only as the reference our own FFT is checked against.
set(MD_POCKETFFT_DIR ${CMAKE_CURRENT_BINARY_DIR}/external/pocketfft)
if(NOT EXISTS ${MD_POCKETFFT_DIR}/pocketfft_hdronly.h)
  file(DOWNLOAD
    https://raw.githubusercontent.com/mreineck/pocketfft/2b80f5e8f323e5c5f5aa8f4f579265d9c364728d/pocketfft_hdronly.h
    ${MD_POCKETFFT_DIR}/pocketfft_hdronly.h
    EXPECTED_HASH SHA256=c24d4e4ad1bc3a4b58fe658b90f3675588d5cb73787fb728e439fa1135c1fe5d
    TLS_VERIFY ON)
endif()

add_executable(md_tests
  support/SignalMath.hpp
  dsp/FftTest.cpp
  dsp/MedianFilterTest.cpp
  dsp/NoteMathTest.cpp
  dsp/PitchStabilizerTest.cpp
  dsp/SignalGeneratorTest.cpp
  dsp/SpectrumAnalyzerTest.cpp
  dsp/WindowTest.cpp
  dsp/YinPitchDetectorTest.cpp
  engine/AnalysisEngineTest.cpp
  engine/OfflineAnalysisTest.cpp
  engine/SpscRingBufferTest.cpp
  engine/TripleBufferTest.cpp
  profiles/InstrumentProfileTest.cpp
  core/AudioBufferTest.cpp
  core/DecibelsTest.cpp
  core/LinearSmootherTest.cpp
  core/ProcessorChainTest.cpp
  core/SineGeneratorTest.cpp
  plugins/GainTest.cpp
  io/WavFileTest.cpp)
target_include_directories(md_tests PRIVATE .)
target_include_directories(md_tests SYSTEM PRIVATE ${MD_POCKETFFT_DIR})
target_compile_definitions(md_tests PRIVATE POCKETFFT_NO_MULTITHREADING
  MD_GOLDEN_DIR="${CMAKE_CURRENT_SOURCE_DIR}/golden")
target_link_libraries(md_tests PRIVATE
  muffledduck::core muffledduck::dsp muffledduck::profiles muffledduck::engine muffledduck::audio_wav muffledduck::plugin_gain muffledduck::io GTest::gtest_main)
md_set_warnings(md_tests)

include(GoogleTest)
gtest_discover_tests(md_tests)
