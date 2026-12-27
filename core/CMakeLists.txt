add_library(md_core
  include/muffledduck/core/AudioBuffer.hpp
  include/muffledduck/core/AudioBufferView.hpp
  include/muffledduck/core/Decibels.hpp
  include/muffledduck/core/DotProduct.hpp
  include/muffledduck/core/IAudioProcessor.hpp
  include/muffledduck/core/ISampleSource.hpp
  include/muffledduck/core/LinearSmoother.hpp
  include/muffledduck/core/ProcessSpec.hpp
  include/muffledduck/core/ProcessorChain.hpp
  include/muffledduck/core/SincFilters.hpp
  include/muffledduck/core/SineGenerator.hpp
  src/AudioBuffer.cpp
  src/ProcessorChain.cpp
  src/SincFilters.cpp
  src/SineGenerator.cpp)
add_library(muffledduck::core ALIAS md_core)
target_include_directories(md_core PUBLIC include)
# Consumers (plugins, apps, the Android JNI library) inherit C++20 from here.
target_compile_features(md_core PUBLIC cxx_std_20)
md_set_warnings(md_core)
