add_library(md_core
  src/AudioBuffer.cpp
  src/ProcessorChain.cpp
  src/SineGenerator.cpp)
add_library(muffledduck::core ALIAS md_core)
target_include_directories(md_core PUBLIC include)
# Consumers (plugins, apps, the Android JNI library) inherit C++20 from here.
target_compile_features(md_core PUBLIC cxx_std_20)
md_set_warnings(md_core)
