# Beat: where a sound's beats are, and the tempo and place that put two sounds together (ADR 0019).
# No file, no thread, no UI.
add_library(md_beat
  include/muffledduck/beat/Beats.hpp
  include/muffledduck/beat/Lines.hpp
  include/muffledduck/beat/Marks.hpp
  include/muffledduck/beat/Match.hpp
  include/muffledduck/beat/Rises.hpp
  include/muffledduck/beat/Sections.hpp
  include/muffledduck/beat/Split.hpp
  src/BeatLine.cpp
  src/BeatLine.hpp
  src/BeatPath.cpp
  src/BeatPath.hpp
  src/KnownBeats.hpp
  src/Beats.cpp
  src/LeastSquares.hpp
  src/Lines.cpp
  src/Marks.cpp
  src/Match.cpp
  src/MatchFrom.hpp
  src/ReferenceBeats.hpp
  src/Repetition.cpp
  src/Repetition.hpp
  src/Rises.cpp
  src/Sections.cpp
  src/Split.cpp
  src/TautString.cpp
  src/TautString.hpp
  src/WrongBeats.cpp
  src/WrongBeats.hpp)
add_library(muffledduck::beat ALIAS md_beat)
target_include_directories(md_beat PUBLIC include)
target_link_libraries(md_beat PUBLIC muffledduck::core muffledduck::dsp)
md_set_warnings(md_beat)
