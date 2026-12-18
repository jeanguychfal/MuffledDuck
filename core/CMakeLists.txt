add_library(md_core
  src/AudioBuffer.cpp
  src/ProcessorChain.cpp
  src/SineGenerator.cpp)
add_library(muffledduck::core ALIAS md_core)
target_include_directories(md_core PUBLIC include)
md_set_warnings(md_core)
