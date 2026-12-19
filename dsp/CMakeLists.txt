# Pure DSP building blocks: no I/O, no threads, no UI. Depends on the standard library only.
add_library(md_dsp
  include/muffledduck/dsp/Fft.hpp
  include/muffledduck/dsp/MedianFilter.hpp
  include/muffledduck/dsp/NoteMath.hpp
  include/muffledduck/dsp/PitchStabilizer.hpp
  include/muffledduck/dsp/SignalGenerator.hpp
  include/muffledduck/dsp/SpectrumAnalyzer.hpp
  include/muffledduck/dsp/Window.hpp
  include/muffledduck/dsp/YinPitchDetector.hpp
  src/Fft.cpp
  src/NoteMath.cpp
  src/PitchStabilizer.cpp
  src/SignalGenerator.cpp
  src/SpectrumAnalyzer.cpp
  src/Window.cpp
  src/YinPitchDetector.cpp)
add_library(muffledduck::dsp ALIAS md_dsp)
target_include_directories(md_dsp PUBLIC include)
target_compile_features(md_dsp PUBLIC cxx_std_20)
md_set_warnings(md_dsp)
