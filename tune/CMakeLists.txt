# Autotune: the notes of a recording, and the sound with them moved (ADR 0013). No file, no thread, no UI.
add_library(md_tune
  include/muffledduck/tune/PitchAnalysis.hpp
  include/muffledduck/tune/PitchMap.hpp
  include/muffledduck/tune/TunedSource.hpp
  src/NoteSplitter.cpp
  src/NoteSplitter.hpp
  src/PitchAnalysis.cpp
  src/PeriodMarks.cpp
  src/PeriodMarks.hpp
  src/PitchPath.cpp
  src/PitchPath.hpp
  src/TunedSource.cpp)
add_library(muffledduck::tune ALIAS md_tune)
target_include_directories(md_tune PUBLIC include)
target_link_libraries(md_tune PUBLIC muffledduck::core muffledduck::dsp)
md_set_warnings(md_tune)
