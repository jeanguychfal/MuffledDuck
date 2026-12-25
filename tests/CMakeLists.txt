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

include(GoogleTest)

# One test program per library: md_tests_<module>, sources in tests/<module>/, CTest label <module>.
# A branch can then build and run only what it changed:
#   cmake --build --preset dev --target md_tests_dsp && ctest --preset dev -L dsp
# scripts/ci/affected.py reads these calls to choose what CI runs on a branch.
function(md_add_module_tests module)
  cmake_parse_arguments(ARG "" "" "SOURCES;LINK" ${ARGN})
  set(target md_tests_${module})
  list(TRANSFORM ARG_SOURCES PREPEND ${module}/)
  add_executable(${target} support/SignalMath.hpp ${ARG_SOURCES})
  target_include_directories(${target} PRIVATE .)
  target_link_libraries(${target} PRIVATE ${ARG_LINK} GTest::gtest_main)
  md_set_warnings(${target})
  gtest_discover_tests(${target} PROPERTIES LABELS ${module})
endfunction()

md_add_module_tests(core
  SOURCES AudioBufferTest.cpp DecibelsTest.cpp LinearSmootherTest.cpp ProcessorChainTest.cpp SineGeneratorTest.cpp
  LINK muffledduck::core)

md_add_module_tests(dsp
  SOURCES FftTest.cpp MedianFilterTest.cpp NoteMathTest.cpp PitchStabilizerTest.cpp SignalGeneratorTest.cpp
    SpectrumAnalyzerTest.cpp WindowTest.cpp YinPitchDetectorTest.cpp
  LINK muffledduck::dsp)
target_include_directories(md_tests_dsp SYSTEM PRIVATE ${MD_POCKETFFT_DIR})
target_compile_definitions(md_tests_dsp PRIVATE POCKETFFT_NO_MULTITHREADING)

md_add_module_tests(profiles
  SOURCES InstrumentProfileTest.cpp
  LINK muffledduck::profiles)

md_add_module_tests(edit
  SOURCES EditedSoundTest.cpp EditSessionTest.cpp PeaksTest.cpp RepeatLayerTest.cpp
  LINK muffledduck::edit)

md_add_module_tests(mix
  SOURCES MixSourceTest.cpp ResampledSourceTest.cpp
  LINK muffledduck::mix)

md_add_module_tests(tune
  SOURCES NoteSplitterTest.cpp PeriodMarksTest.cpp PitchAnalysisTest.cpp PitchPathTest.cpp TunedSourceTest.cpp
  LINK muffledduck::tune)
target_include_directories(md_tests_tune PRIVATE ${PROJECT_SOURCE_DIR}/tune/src)

md_add_module_tests(tempo
  SOURCES TempoSourceTest.cpp
  LINK muffledduck::tempo)

md_add_module_tests(beat
  SOURCES BeatsTest.cpp MatchTest.cpp RisesTest.cpp
  LINK muffledduck::beat)

md_add_module_tests(engine
  SOURCES AnalysisEngineTest.cpp MiniaudioOutputTest.cpp OfflineAnalysisTest.cpp SpscRingBufferTest.cpp
    TakeRecorderTest.cpp TripleBufferTest.cpp
  LINK muffledduck::engine muffledduck::audio_miniaudio muffledduck::audio_wav muffledduck::io)
target_compile_definitions(md_tests_engine PRIVATE MD_GOLDEN_DIR="${CMAKE_CURRENT_SOURCE_DIR}/golden")

md_add_module_tests(bridge
  SOURCES ClipRendererTest.cpp MixWriterTest.cpp PitchFinderTest.cpp SoundImportTest.cpp ToneRendererTest.cpp
    TrackSoundTest.cpp TunerHostTest.cpp
  LINK muffledduck::bridge)
target_compile_definitions(md_tests_bridge PRIVATE MD_SOUNDS_DIR="${CMAKE_CURRENT_SOURCE_DIR}/sounds")

md_add_module_tests(plugins
  SOURCES GainTest.cpp
  LINK muffledduck::plugin_gain)

md_add_module_tests(io
  SOURCES SoundFileTest.cpp WavAppenderTest.cpp WavFileTest.cpp WavReaderTest.cpp
  LINK muffledduck::io muffledduck::io_sound)
target_compile_definitions(md_tests_io PRIVATE MD_SOUNDS_DIR="${CMAKE_CURRENT_SOURCE_DIR}/sounds")
