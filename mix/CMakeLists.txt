# The sum of several sounds, each with its start and gain (ADR 0011). No file, no thread, no UI.
add_library(md_mix
  include/muffledduck/mix/MixSource.hpp
  include/muffledduck/mix/ResampledSource.hpp
  src/MixSource.cpp
  src/ResampledSource.cpp)
add_library(muffledduck::mix ALIAS md_mix)
target_include_directories(md_mix PUBLIC include)
target_link_libraries(md_mix PUBLIC muffledduck::core)
md_set_warnings(md_mix)
